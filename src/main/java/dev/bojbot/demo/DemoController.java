package dev.bojbot.demo;

import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 데모 장애 켜고 끄기. 예: {"solvedAcDown": true}, {"slackDown": false}, {"solvedAcErrorRate": 0.3} */
@RestController
@Profile("demo")
@RequestMapping("/api/v1/demo")
@RequiredArgsConstructor
public class DemoController {

    private final DemoFaults faults;
    private final DemoWorld world;

    @GetMapping("/faults")
    public DemoFaults.Settings faults() {
        return faults.current();
    }

    @PostMapping("/faults")
    public DemoFaults.Settings setFaults(@RequestBody DemoFaults.Settings settings) {
        faults.apply(settings);
        return faults.current();
    }

    @GetMapping("/world")
    public Map<String, Object> world() {
        return Map.of("users", world.handles().size(), "totalSolves", world.totalSolves());
    }
}
