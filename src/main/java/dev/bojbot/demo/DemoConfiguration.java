package dev.bojbot.demo;

import dev.bojbot.member.data.entity.Member;
import dev.bojbot.member.data.repository.MemberRepository;
import dev.bojbot.notification.Notifier;
import java.time.Clock;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Slf4j
@Configuration
@Profile("demo")
public class DemoConfiguration {

    @Bean
    Notifier demoSlack(DemoFaults faults) {
        return new DemoSlack(faults);
    }

    /** 가짜 사용자를 멤버로 등록한다. 이미 있으면 건너뛴다. */
    @Bean
    ApplicationRunner demoSeeder(DemoWorld world, MemberRepository memberRepository, Clock clock) {
        return args -> {
            Set<String> existing = memberRepository.findAll().stream().map(Member::getHandle)
                    .collect(Collectors.toSet());
            int added = 0;
            for (String handle : world.handles()) {
                if (!existing.contains(handle)) {
                    memberRepository.save(new Member("U-" + handle, handle, clock.instant()));
                    added++;
                }
            }
            log.info("데모 멤버 {}명 추가 (전체 {}명)", added, world.handles().size());
        };
    }
}
