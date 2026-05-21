package com.grid07.api.config;

import com.grid07.api.entity.Bot;
import com.grid07.api.entity.User;
import com.grid07.api.repository.BotRepository;
import com.grid07.api.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

/**
 * Seeds the database with sample Users and Bots on startup.
 * This makes it easy to test the API immediately without manually creating entities.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class DataSeeder implements CommandLineRunner {

    private final UserRepository userRepository;
    private final BotRepository botRepository;

    @Override
    public void run(String... args) {
        // Only seed if database is empty
        if (userRepository.count() > 0) {
            log.info("Database already seeded. Skipping...");
            return;
        }

        log.info("=== Seeding Database ===");

        // Create sample users
        User user1 = userRepository.save(User.builder().username("alice").isPremium(true).build());
        User user2 = userRepository.save(User.builder().username("bob").isPremium(false).build());
        User user3 = userRepository.save(User.builder().username("charlie").isPremium(true).build());
        User user4 = userRepository.save(User.builder().username("diana").isPremium(false).build());
        User user5 = userRepository.save(User.builder().username("eve").isPremium(false).build());

        log.info("Created {} users: {}, {}, {}, {}, {}",
                5, user1.getUsername(), user2.getUsername(), user3.getUsername(),
                user4.getUsername(), user5.getUsername());

        // Create sample bots
        Bot bot1 = botRepository.save(Bot.builder()
                .name("TechBot").personaDescription("A helpful bot that discusses technology trends").build());
        Bot bot2 = botRepository.save(Bot.builder()
                .name("JokeBot").personaDescription("A fun bot that tells jokes and makes witty comments").build());
        Bot bot3 = botRepository.save(Bot.builder()
                .name("NewsBot").personaDescription("A bot that shares and discusses latest news").build());
        Bot bot4 = botRepository.save(Bot.builder()
                .name("AdviceBot").personaDescription("A bot that gives life and career advice").build());
        Bot bot5 = botRepository.save(Bot.builder()
                .name("DebateBot").personaDescription("A bot that engages in healthy debates on various topics").build());

        log.info("Created {} bots: {}, {}, {}, {}, {}",
                5, bot1.getName(), bot2.getName(), bot3.getName(),
                bot4.getName(), bot5.getName());

        log.info("=== Database Seeding Complete ===");
        log.info("Users IDs: {}-{}, Bot IDs: {}-{}",
                user1.getId(), user5.getId(), bot1.getId(), bot5.getId());
    }
}
