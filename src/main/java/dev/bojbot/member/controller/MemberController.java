package dev.bojbot.member.controller;

import dev.bojbot.member.data.entity.Member;
import dev.bojbot.member.data.repository.MemberRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 멤버 등록. 슬랙 슬래시 명령어(/연동)를 붙이기 전까지 쓰는 임시 API다.
 * 인증이 없으니 로컬에서만 쓴다.
 */
@RestController
@RequestMapping("/api/v1/members")
@RequiredArgsConstructor
public class MemberController {

    private final MemberRepository memberRepository;
    private final Clock clock;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MemberResponse register(@Valid @RequestBody RegisterRequest request) {
        Member member = memberRepository.save(new Member(request.slackUserId(), request.handle(), clock.instant()));
        return MemberResponse.from(member);
    }

    @GetMapping
    public List<MemberResponse> list() {
        return memberRepository.findAll().stream().map(MemberResponse::from).toList();
    }

    public record RegisterRequest(@NotBlank String slackUserId, @NotBlank String handle) {
    }

    public record MemberResponse(Long id, String slackUserId, String handle, java.time.Instant lastSeenAt) {
        static MemberResponse from(Member m) {
            return new MemberResponse(m.getId(), m.getSlackUserId(), m.getHandle(), m.getLastSeenAt());
        }
    }
}
