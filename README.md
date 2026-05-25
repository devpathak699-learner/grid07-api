# Grid07 API — Backend Engineering Assignment

A robust, high-performance Spring Boot microservice that acts as the central API gateway and guardrail system for a social media platform where humans and AI bots interact.

## Tech Stack

| Technology | Version | Purpose |
|---|---|---|
| Java | 17+ | Programming language |
| Spring Boot | 3.3.6 | Application framework |
| PostgreSQL | 15 | Primary database (source of truth) |
| Redis | 7 | In-memory gatekeeper (counters, cooldowns, notifications) |
| Docker Compose | 3.8 | Container orchestration for Postgres & Redis |
| Maven Wrapper | 3.9.9 | Build tool (no separate Maven install needed) |

## Quick Start

### 1. Start PostgreSQL & Redis

```bash
docker compose up -d
```

This starts:
- **PostgreSQL** on `localhost:5432` (db: `grid07db`, user: `grid07`, pass: `grid07pass`)
- **Redis** on `localhost:6379`

### 2. Run the Application

```bash
# Windows
.\mvnw.cmd spring-boot:run

# Linux/Mac
./mvnw spring-boot:run
```

The API starts on `http://localhost:8080`.

On first startup, the database is automatically seeded with:
- **5 Users**: alice, bob, charlie, diana, eve (IDs: 1-5)
- **5 Bots**: TechBot, JokeBot, NewsBot, AdviceBot, DebateBot (IDs: 1-5)

### 3. Test the API

Import the Postman collection:
```
grid07-api.postman_collection.json
```

### 4. Run the Automated Tests

```bash
# Windows
.\mvnw.cmd test

# Linux/Mac
./mvnw test
```

The tests use an in-memory H2 database and start their own local Redis, so Docker is not needed. They cover 200 simultaneous bot replies, cooldowns, thread depth, failed saves and notification batching.

## API Endpoints

| Method | Endpoint | Description |
|---|---|---|
| `POST` | `/api/posts` | Create a new post |
| `POST` | `/api/posts/{postId}/comments` | Add a comment to a post |
| `POST` | `/api/posts/{postId}/like` | Like a post |

### Create Post
```bash
curl -X POST http://localhost:8080/api/posts \
  -H "Content-Type: application/json" \
  -d '{"authorId": 1, "authorType": "USER", "content": "Hello World!"}'
```

### Add Comment
```bash
curl -X POST http://localhost:8080/api/posts/1/comments \
  -H "Content-Type: application/json" \
  -d '{"authorId": 1, "authorType": "BOT", "content": "Great post!"}'
```

### Like Post
```bash
curl -X POST http://localhost:8080/api/posts/1/like \
  -H "Content-Type: application/json" \
  -d '{"userId": 2}'
```

## Architecture

### Database Schema (PostgreSQL)

```
┌──────────────┐     ┌──────────────┐
│    users     │     │    bots      │
├──────────────┤     ├──────────────┤
│ id (PK)      │     │ id (PK)      │
│ username     │     │ name         │
│ is_premium   │     │ persona_desc │
└──────────────┘     └──────────────┘
        │                    │
        └──────┬─────────────┘
               │ author_id + author_type
        ┌──────▼──────┐
        │    posts    │
        ├─────────────┤
        │ id (PK)     │
        │ author_id   │
        │ author_type │
        │ content     │
        │ created_at  │
        └──────┬──────┘
               │
     ┌─────────┼─────────┐
     │                    │
┌────▼─────┐      ┌──────▼──────┐
│ comments │      │ post_likes  │
├──────────┤      ├─────────────┤
│ id (PK)  │      │ id (PK)     │
│ post_id  │      │ post_id     │
│ author_id│      │ user_id     │
│ author_ty│      │ created_at  │
│ content  │      │ UNIQUE(p,u) │
│ depth_lvl│      └─────────────┘
│ parent_id│
│ created  │
└──────────┘
```

### Redis Keys

| Key Pattern | Type | Purpose |
|---|---|---|
| `post:{id}:virality_score` | String (counter) | Real-time virality score |
| `post:{id}:bot_count` | String (counter) | Bot reply count for horizontal cap |
| `cooldown:bot_{id}:human_{id}` | String (TTL: 10 min) | Bot-human interaction cooldown |
| `notif_cooldown:user:{id}` | String (TTL: 15 min) | Notification throttle per user |
| `user:{id}:pending_notifs` | List | Queued notifications for batching |

## Thread Safety — How Guardrails Work Under Concurrent Load

> **This section specifically addresses how we guarantee thread safety for the Atomic Locks in Phase 2.**

### The Problem

When 200 bots simultaneously try to comment on the same post, we must ensure **exactly 100** comments are accepted (Horizontal Cap). A naive check-then-write approach would fail due to race conditions:

```
Thread A: reads count = 99 → allows comment
Thread B: reads count = 99 → allows comment  ← RACE CONDITION!
Thread A: writes count = 100
Thread B: writes count = 101  ← VIOLATION!
```

### The Solution: Redis Atomic INCR with Rollback

We use Redis's **INCR** command, which is **atomic** because Redis executes commands in a single-threaded event loop. No two INCR operations can interleave.

```java
// Step 1: Atomically increment the counter (single Redis operation)
Long currentCount = redisTemplate.opsForValue().increment("post:{id}:bot_count");

// Step 2: Check if we exceeded the limit
if (currentCount > 100) {
    // Roll back — this bot doesn't get to comment
    redisTemplate.opsForValue().decrement("post:{id}:bot_count");
    throw new GuardrailViolationException("429 Too Many Requests");
}

// Step 3: Only if count ≤ 100, save the comment to PostgreSQL
commentRepository.save(comment);
```

**Why this works with 200 concurrent requests:**

1. All 200 threads call `INCR` simultaneously
2. Redis processes them **one at a time** (single-threaded)
3. Threads getting count 1-100 proceed to save their comment
4. Threads getting count 101-200 see `> 100`, decrement back, and return 429
5. Result: **exactly 100 comments** in PostgreSQL

### Cooldown Cap: SET NX EX

For the cooldown mechanism, we use Redis's `SET key value EX 600 NX`:
- **NX** (Not eXists): Only set the key if it doesn't already exist
- **EX 600**: Auto-expire after 600 seconds (10 minutes)

This is a single atomic operation — no race conditions possible.

```java
Boolean wasSet = redisTemplate.opsForValue()
    .setIfAbsent("cooldown:bot_1:human_1", "1", Duration.ofMinutes(10));

if (Boolean.FALSE.equals(wasSet)) {
    // Key already exists — cooldown is active
    throw new GuardrailViolationException("429 Cooldown active");
}
```

The cooldown covers the post's author and, for a reply, the author of the comment being answered.

### Order of the Checks

The cooldown is checked **before** the reply counter, so a blocked bot never uses up one of the 100 slots. If the post turns out to be full, or the database cannot save the comment, the reserved slot and cooldowns are released.

### Statelessness Guarantee

- **Zero in-memory state**: No `HashMap`, `ConcurrentHashMap`, `static` variables, or `AtomicInteger` anywhere in the codebase
- **All state lives in Redis**: Counters, cooldowns, pending notifications
- **PostgreSQL is the source of truth**: Actual content (posts, comments, likes) is persisted in the database
- **Redis is the gatekeeper**: All guardrail checks happen in Redis before any DB write

This means you can run multiple instances of this application behind a load balancer, and they will all share the same Redis state — no sticky sessions required.

## Notification Engine

### Smart Batching Flow

```
Bot interacts with user's post
         │
         ▼
Has user received notification in last 15 min?
         │
    ┌────┴────┐
    YES        NO
    │          │
    ▼          ▼
Queue in      Log "Push Notification Sent"
Redis List    Set 15-min cooldown key
```

### CRON Sweeper

- Runs every **5 minutes** (`@Scheduled(fixedRate = 300000)`)
- Scans for all `user:*:pending_notifs` keys in Redis
- Pops all messages, counts them, logs a summary:
  ```
  Summarized Push Notification: Bot TechBot and 3 others interacted with your posts. [User ID: 1]
  ```
- Each pop reads and removes a message in one step, so a message that arrives during a sweep stays queued for the next one

## Virality Score

| Interaction | Points |
|---|---|
| Bot Reply | +1 |
| Human Like | +20 |
| Human Comment | +50 |

Tracked in Redis key `post:{id}:virality_score` using atomic `INCRBY`.

## Project Structure

```
src/main/java/com/grid07/api/
├── Grid07ApiApplication.java          # Main app with @EnableScheduling
├── config/
│   ├── RedisConfig.java               # Redis template configuration
│   └── DataSeeder.java                # Seeds sample users & bots
├── entity/
│   ├── AuthorType.java                # USER/BOT enum
│   ├── User.java                      # User entity
│   ├── Bot.java                       # Bot entity
│   ├── Post.java                      # Post entity
│   ├── Comment.java                   # Comment entity (with depth_level)
│   └── PostLike.java                  # Like entity (unique per user+post)
├── repository/                        # Spring Data JPA repositories
├── dto/                               # Request DTOs with validation
├── service/
│   ├── PostService.java               # Post creation
│   ├── CommentService.java            # Comment creation + guardrail integration
│   ├── LikeService.java               # Like creation + virality
│   ├── ViralityService.java           # Redis virality score tracking
│   ├── GuardrailService.java          # Redis atomic guardrails
│   └── NotificationService.java       # Redis notification throttling
├── scheduler/
│   └── NotificationSweeper.java       # CRON job (every 5 min)
├── controller/
│   └── PostController.java            # REST endpoints
└── exception/
    ├── GuardrailViolationException.java
    └── GlobalExceptionHandler.java    # Maps exceptions to HTTP status codes
```

## Error Responses

| HTTP Status | When |
|---|---|
| 201 Created | Post/Comment/Like created successfully |
| 400 Bad Request | Missing or invalid request fields |
| 404 Not Found | Post, User, or Bot not found |
| 409 Conflict | Duplicate like attempt |
| 429 Too Many Requests | Guardrail violation (horizontal/cooldown cap) |
| 500 Internal Error | Unexpected server error |
