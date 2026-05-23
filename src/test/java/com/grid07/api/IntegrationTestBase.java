package com.grid07.api;

import com.grid07.api.dto.CreateCommentRequest;
import com.grid07.api.entity.AuthorType;
import com.grid07.api.entity.Bot;
import com.grid07.api.entity.Comment;
import com.grid07.api.entity.Post;
import com.grid07.api.entity.User;
import com.grid07.api.repository.BotRepository;
import com.grid07.api.repository.CommentRepository;
import com.grid07.api.repository.PostLikeRepository;
import com.grid07.api.repository.PostRepository;
import com.grid07.api.repository.UserRepository;
import com.grid07.api.service.CommentService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import redis.embedded.RedisServer;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.UUID;

/**
 * Starts the whole application against an in-memory database and a real local Redis server.
 * Every test begins with empty Redis data and no posts.
 */
@SpringBootTest
@ActiveProfiles("test")
abstract class IntegrationTestBase {

    private static final int REDIS_PORT = startRedis();

    @Autowired protected StringRedisTemplate redis;
    @Autowired protected CommentService commentService;
    @Autowired protected CommentRepository comments;
    @Autowired protected PostRepository posts;
    @Autowired protected PostLikeRepository likes;
    @Autowired protected UserRepository users;
    @Autowired protected BotRepository bots;

    private static int startRedis() {
        try {
            int port;
            try (ServerSocket socket = new ServerSocket(0)) {
                port = socket.getLocalPort();
            }
            RedisServer server = RedisServer.newRedisServer().port(port).setting("bind 127.0.0.1").build();
            server.start();
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    server.stop();
                } catch (IOException ignored) {
                    // The test run is ending anyway
                }
            }));
            return port;
        } catch (IOException e) {
            throw new IllegalStateException("Could not start Redis for the tests", e);
        }
    }

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> REDIS_PORT);
    }

    @BeforeEach
    void cleanUp() {
        redis.execute((org.springframework.data.redis.core.RedisCallback<Void>) connection -> {
            connection.serverCommands().flushAll();
            return null;
        });
        comments.deleteAll();
        likes.deleteAll();
        posts.deleteAll();
    }

    protected Long newUser() {
        return users.save(User.builder().username("user-" + UUID.randomUUID()).build()).getId();
    }

    protected Long newBot() {
        return bots.save(Bot.builder().name("TestBot").build()).getId();
    }

    protected Long postBy(AuthorType type, Long authorId) {
        return posts.save(Post.builder().authorId(authorId).authorType(type).content("Hello").build()).getId();
    }

    protected Comment comment(Long postId, AuthorType type, Long authorId, Long parentId) {
        return comment(postId, type, authorId, parentId, "Nice post");
    }

    protected Comment comment(Long postId, AuthorType type, Long authorId, Long parentId, String content) {
        CreateCommentRequest request = new CreateCommentRequest();
        request.setAuthorId(authorId);
        request.setAuthorType(type);
        request.setContent(content);
        request.setParentCommentId(parentId);
        return commentService.addComment(postId, request);
    }

    protected String botCount(Long postId) {
        return redis.opsForValue().get("post:" + postId + ":bot_count");
    }
}
