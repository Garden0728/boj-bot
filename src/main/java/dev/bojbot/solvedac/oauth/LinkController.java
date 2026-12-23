package dev.bojbot.solvedac.oauth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.net.URI;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

/**
 * solved.ac 연동. 슬랙 /연동 명령어를 붙이기 전까지는 POST /api/v1/members/link로 링크를 만든다(로컬 전용, 인증 없음).
 */
@RestController
@RequiredArgsConstructor
public class LinkController {

    private final LinkService linkService;
    private final SolvedAcOAuthProperties properties;

    @PostMapping("/api/v1/members/link")
    public Map<String, String> createLink(@Valid @RequestBody LinkRequest request) {
        ensureConfigured();
        String token = linkService.createLink(request.slackUserId());
        return Map.of("url", "/oauth/solvedac/start?link=" + token);
    }

    @GetMapping("/oauth/solvedac/start")
    public ResponseEntity<Void> start(@RequestParam("link") String link) {
        ensureConfigured();
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(linkService.authorizeUrl(link))).build();
    }

    @GetMapping(path = "/oauth/solvedac/callback", produces = MediaType.TEXT_HTML_VALUE)
    public String callback(@RequestParam(required = false) String code, @RequestParam(required = false) String state,
                           @RequestParam(required = false) String error) {
        if (error != null) {
            return page("연동 취소", "solved.ac에서 연동을 취소했어요 (" + error + ").");
        }
        String handle = linkService.complete(code, state);
        return page("연동 완료", handle + " 계정이 연결됐어요. 이 창은 닫아도 돼요.");
    }

    @ExceptionHandler(LinkService.LinkException.class)
    public ResponseEntity<String> linkFailed(LinkService.LinkException e) {
        return ResponseEntity.badRequest().contentType(MediaType.TEXT_HTML).body(page("연동 실패", e.getMessage()));
    }

    private void ensureConfigured() {
        if (!properties.configured()) {
            throw new LinkService.LinkException("서버에 SOLVEDAC_REDIRECT_URI 또는 TOKEN_ENCRYPTION_KEY가 없어 연동을 쓸 수 없어요");
        }
    }

    private static String page(String title, String message) {
        return "<!doctype html><meta charset=utf-8><title>" + HtmlUtils.htmlEscape(title) + "</title>"
                + "<body style=\"font-family:sans-serif;padding:48px\"><h2>" + HtmlUtils.htmlEscape(title) + "</h2><p>"
                + HtmlUtils.htmlEscape(message) + "</p></body>";
    }

    public record LinkRequest(@NotBlank String slackUserId) {
    }
}
