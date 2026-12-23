package dev.bojbot.solvedac.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record Problem(int problemId, int level, List<ProblemTitle> titles) {

    public Problem {
        titles = titles == null ? List.of() : List.copyOf(titles);
    }

    /** 한국어 제목이 있으면 그것, 없으면 원제. */
    public String displayTitle() {
        return titles.stream().filter(t -> "ko".equals(t.language())).findFirst()
                .or(() -> titles.stream().filter(ProblemTitle::isOriginal).findFirst())
                .or(() -> titles.stream().findFirst())
                .map(ProblemTitle::title)
                .orElse(String.valueOf(problemId));
    }
}
