package com.liyuanqing.dq.service;

import com.liyuanqing.dq.model.Step3Models.CaseSearchMatch;
import com.liyuanqing.dq.model.Step3Models.QualityCase;
import com.liyuanqing.dq.repository.CaseAndTraceRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class CaseLibraryService {

    private static final int RULE_CODE_WEIGHT = 6;
    private static final int KEYWORDS_WEIGHT = 4;
    private static final int TITLE_WEIGHT = 2;
    private static final int BODY_WEIGHT = 1;

    private static final List<String> NEGATION_MARKERS = List.of(
            "没有", "并未", "并非", "未见", "无", "未", "非", "不", "without", "not", "no"
    );

    private final CaseAndTraceRepository repository;

    public CaseLibraryService(CaseAndTraceRepository repository) {
        this.repository = repository;
    }

    public List<CaseSearchMatch> search(String ruleCode, String keyword, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        String normRule = (ruleCode == null || ruleCode.isBlank()) ? null : ruleCode.trim().toUpperCase(Locale.ROOT);
        List<String> tokens = tokenizeUnique(keyword);

        List<QualityCase> all = repository.findAllCases();
        if (normRule == null && tokens.isEmpty()) {
            return all.stream()
                    .limit(safeLimit)
                    .map(c -> new CaseSearchMatch(c, 1, List.of("all")))
                    .toList();
        }

        List<CaseSearchMatch> matches = new ArrayList<>();
        for (QualityCase c : all) {
            int score = 0;
            List<String> reasons = new ArrayList<>();

            if (normRule != null) {
                boolean ruleHit = c.ruleCodes().stream()
                        .anyMatch(rc -> rc.equalsIgnoreCase(normRule));
                if (ruleHit) {
                    score += RULE_CODE_WEIGHT;
                    reasons.add("ruleCode=" + normRule);
                }
            }

            if (!tokens.isEmpty()) {
                String keywordsText = safeLower(c.keywords());
                String titleText = safeLower(c.title());
                String bodyText = safeLower(c.symptomPattern()) + " " + safeLower(c.rootCauseDetail());

                for (String token : tokens) {
                    if (keywordsText.contains(token)) {
                        score += KEYWORDS_WEIGHT;
                        reasons.add("keywords=" + token);
                    } else if (containsPositive(titleText, token)) {
                        score += TITLE_WEIGHT;
                        reasons.add("title=" + token);
                    } else if (containsPositive(bodyText, token)) {
                        score += BODY_WEIGHT;
                        reasons.add("body=" + token);
                    }
                }
            }

            if (score > 0) {
                matches.add(new CaseSearchMatch(c, score, List.copyOf(reasons)));
            }
        }

        return matches.stream()
                .sorted(Comparator.comparingInt(CaseSearchMatch::matchScore).reversed()
                        .thenComparing(m -> m.qualityCase().caseId()))
                .limit(safeLimit)
                .toList();
    }

    private List<String> tokenizeUnique(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return List.of();
        }
        String[] raw = keyword.trim().split("[\\s,，;；]+");
        Set<String> unique = new LinkedHashSet<>();
        for (String part : raw) {
            String trimmed = part.trim().toLowerCase(Locale.ROOT);
            if (!trimmed.isEmpty()) {
                unique.add(trimmed);
            }
        }
        return List.copyOf(unique);
    }

    /**
     * Checks whether {@code token} appears in {@code text} at least once outside an immediate
     * negation window (e.g. "无超时/断连异常" suppresses both "超时" and "断连").
     */
    private boolean containsPositive(String text, String token) {
        if (text.isEmpty() || token.isEmpty()) {
            return false;
        }
        int from = 0;
        while (true) {
            int idx = text.indexOf(token, from);
            if (idx < 0) {
                return false;
            }
            if (!isNegatedAt(text, idx)) {
                return true;
            }
            from = idx + token.length();
        }
    }

    private boolean isNegatedAt(String text, int tokenStart) {
        // Inspect the same clause segment immediately preceding tokenStart (up to 8 chars, stopping at major punctuation).
        int scanStart = Math.max(0, tokenStart - 8);
        String prefix = text.substring(scanStart, tokenStart);
        int clauseBreak = lastClauseBreak(prefix);
        if (clauseBreak >= 0) {
            prefix = prefix.substring(clauseBreak + 1);
        }
        String trimmed = prefix.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        for (String marker : NEGATION_MARKERS) {
            if (isAsciiWord(marker)) {
                if (trimmed.equals(marker) || trimmed.endsWith(" " + marker)) {
                    return true;
                }
            } else if (trimmed.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    private int lastClauseBreak(String s) {
        int last = -1;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '，' || ch == ',' || ch == '。' || ch == ';' || ch == '；' || ch == '：' || ch == ':') {
                last = i;
            }
        }
        return last;
    }

    private boolean isAsciiWord(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) > 127) {
                return false;
            }
        }
        return true;
    }

    private static String safeLower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }
}
