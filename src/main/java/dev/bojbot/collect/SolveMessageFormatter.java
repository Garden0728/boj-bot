package dev.bojbot.collect;

import dev.bojbot.solvedac.dto.Problem;

public final class SolveMessageFormatter {

    private static final String[] TIERS = {"Bronze", "Silver", "Gold", "Platinum", "Diamond", "Ruby"};
    private static final String[] STEPS = {"V", "IV", "III", "II", "I"};

    private SolveMessageFormatter() {
    }

    public static String format(String handle, Problem problem) {
        return "%s 님이 <https://www.acmicpc.net/problem/%d|%d번 %s> 해결 (%s)".formatted(
                handle, problem.problemId(), problem.problemId(), problem.displayTitle(), tier(problem.level()));
    }

    /** solved.ac 레벨 1~30을 티어 이름으로. 0은 Unrated. */
    public static String tier(int level) {
        if (level <= 0 || level > 30) {
            return "Unrated";
        }
        int index = level - 1;
        return TIERS[index / 5] + " " + STEPS[index % 5];
    }
}
