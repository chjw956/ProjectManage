package com.example.projtrack.docqa.answer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 규칙 응답 고정 문장 틀 (slice-evidence-qa.md §C). 문장을 지어내지 않고 값만 채운다. 테스트로 문장을 고정한다.
 * 금액은 이미 {@code BudgetAmountMasker}를 거친 값만 받는다 (null이면 문장에서 뺀다).
 */
public final class AnswerTexts {

    private AnswerTexts() {}

    public static final String GOV_ONLY = "증빙·의무 일정·비목은 정부사업에서만 물어볼 수 있습니다. 대신 파일 본문에서 찾았습니다.";
    public static final String HELP = "이렇게 물어볼 수 있습니다. 답에는 근거 링크가 붙고, 판단은 원본을 확인하세요.";
    public static final String NO_GRANT = "협약 정보가 아직 없어 답할 수 없습니다. 정부사업 화면에서 협약을 먼저 등록해 주세요.";
    public static final String EVIDENCE_NEED_TARGET =
        "어느 집행 항목·의무 일정의 증빙인지 이름이나 증빙 유형을 함께 물어봐 주세요. 예: \"선금 세금계산서 어디 있어?\"";
    public static final String WHICH_ONE = "어느 항목인가요?";

    private static final Map<String, String> EVIDENCE_STATUS = Map.of(
        "MISSING", "미제출", "SUBMITTED", "제출", "CONFIRMED", "확인완료", "NOT_APPLICABLE", "해당없음");
    private static final Map<String, String> PAYMENT_STATUS = Map.of("PLANNED", "예정", "PAID", "집행", "DELAYED", "지연");
    private static final Map<String, String> OBLIGATION_STATUS = Map.of("PENDING", "대기", "DONE", "완료", "OVERDUE", "기한 초과");

    public static String evidenceStatus(String s) {
        return EVIDENCE_STATUS.getOrDefault(s, s);
    }

    public static String paymentStatus(String s) {
        return PAYMENT_STATUS.getOrDefault(s, s);
    }

    public static String obligationStatus(String s) {
        return OBLIGATION_STATUS.getOrDefault(s, s);
    }

    /** 받침이 있으면 {@code withFinal}, 없으면 {@code without} (한글이 아니면 받침 없음으로 본다) */
    public static String josa(String word, String withFinal, String without) {
        if (word == null || word.isEmpty()) return without;
        char c = word.charAt(word.length() - 1);
        if (c >= 0xAC00 && c <= 0xD7A3) return (c - 0xAC00) % 28 != 0 ? withFinal : without;
        if (Character.isDigit(c)) return "136780".indexOf(c) >= 0 ? withFinal : without; // 일·삼·육·칠·팔·영
        return without;
    }

    /** 공통 규칙: 음수 = 남은 일수(D-3), 0 = D-day, 양수 = 지난 일수(D+3) */
    public static String dDay(long d) {
        return d == 0 ? "D-day" : d < 0 ? "D" + d : "D+" + d;
    }

    public static String million(BigDecimal m) {
        return m == null ? null : m.stripTrailingZeros().toPlainString() + "백만원";
    }

    public static String rate(BigDecimal r) {
        return r == null ? "예산 미정" : r.stripTrailingZeros().toPlainString() + "%";
    }

    /** 질문 범위 앞말: "이번 달 " / "연구장비비 " / "" */
    public static String scope(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) if (p != null && !p.isBlank()) sb.append(p).append(' ');
        return sb.toString();
    }

    // ---------------------------------------------------------------- 증빙

    public static String evidenceMissing(String scope, int count, int shown, List<String> byLine) {
        if (count == 0) return scope + "증빙 누락이 없습니다.";
        StringBuilder sb = new StringBuilder(scope).append("증빙 누락 ").append(count).append("건입니다.");
        if (byLine != null && !byLine.isEmpty()) sb.append(" 비목별: ").append(String.join(", ", byLine)).append('.');
        return sb.append(more(count, shown)).toString();
    }

    public static String evidenceUnconfirmed(String scope, int count, int shown) {
        if (count == 0) return scope + "확인을 기다리는 증빙이 없습니다.";
        return scope + "제출됐지만 확인완료가 아닌 증빙 " + count + "건입니다." + more(count, shown);
    }

    /**
     * 증빙 1건: "가상 AI 서버 도입 선금의 세금계산서는 미제출입니다. 실집행일은 2026-04-28입니다."
     *
     * @param targetType PAYMENT / OBLIGATION
     * @param missing    누락(집행 항목은 실집행이 있다는 뜻)
     */
    public static String evidenceOne(String targetName, String typeName, String status, String targetType,
                                      LocalDate targetDate, boolean missing, int fileCount) {
        String subject = targetName + "의 " + typeName + josa(typeName, "은", "는");
        String s = switch (status) {
            case "MISSING" -> subject + " 미제출입니다.";
            case "SUBMITTED" -> subject + " 제출되어 확인을 기다리고 있습니다.";
            case "CONFIRMED" -> subject + " 확인완료입니다.";
            case "NOT_APPLICABLE" -> subject + " 해당없음으로 처리되었습니다.";
            default -> subject + " " + status + "입니다.";
        };
        if (targetDate != null) {
            if ("OBLIGATION".equals(targetType)) s += " 기한은 " + targetDate + "입니다.";
            else if (missing) s += " 실집행일은 " + targetDate + "입니다.";
        }
        if (fileCount > 0) s += " 연결된 파일 " + fileCount + "개를 아래에 붙였습니다.";
        return s;
    }

    public static String evidenceMany(String typeName, int count, int shown) {
        if (count == 0) return (typeName == null ? "" : typeName + " ") + "증빙 항목이 없습니다.";
        return (typeName == null ? "" : typeName + " ") + "증빙 " + count + "건을 찾았습니다." + more(count, shown);
    }

    // ---------------------------------------------------------------- 의무 일정

    public static String obligationNone(String scope) {
        return scope + "남은 의무 일정이 없습니다.";
    }

    /** "다음 기한은 1차년도 중간보고, 2026-12-23(D-7)입니다. 기한을 넘긴 일정이 1건 있습니다." */
    public static String obligationNext(String title, LocalDate deadline, long dDay, int overdue, int count, int shown) {
        StringBuilder sb = new StringBuilder();
        if (overdue > 0) sb.append("기한을 넘긴 일정이 ").append(overdue).append("건 있습니다. 가장 오래된 것은 ");
        else sb.append("다음 기한은 ");
        sb.append(title).append(", ").append(deadline).append('(').append(dDay(dDay)).append(")입니다.");
        if (count > 1) sb.append(" 남은 일정은 모두 ").append(count).append("건입니다.");
        return sb.append(more(count, shown)).toString();
    }

    public static String obligationSub(LocalDate deadline, long dDay, String status, int evidenceLeft) {
        String s = "기한 " + deadline + " · " + dDay(dDay) + " · " + obligationStatus(status);
        return evidenceLeft > 0 ? s + " · 남은 증빙 " + evidenceLeft + "건" : s;
    }

    // ---------------------------------------------------------------- 비목

    /** 금액(백만원)은 금액 권한이 없으면 null → 문장에서 뺀다 */
    public static String budgetLineOne(String name, BigDecimal rate, int paidCount, BigDecimal budgetMillion,
                                       BigDecimal executedMillion, BigDecimal remainingMillion) {
        StringBuilder sb = new StringBuilder(name).append(" 집행률은 ").append(rate(rate))
            .append("입니다(집행 ").append(paidCount).append("건).");
        if (budgetMillion != null && executedMillion != null) {
            sb.append(" 예산 ").append(million(budgetMillion)).append(" 중 ").append(million(executedMillion))
                .append(" 집행, 잔액 ").append(million(remainingMillion)).append('.');
        }
        return sb.toString();
    }

    public static String budgetLines(int lineCount, BigDecimal totalRate) {
        if (lineCount == 0) return "등록된 비목이 없습니다.";
        return "비목 " + lineCount + "개, 전체 집행률은 " + rate(totalRate) + "입니다.";
    }

    public static String budgetLineSub(BigDecimal rate, int paidCount, BigDecimal budgetMillion, BigDecimal executedMillion) {
        String s = "집행률 " + rate(rate) + " · 집행 " + paidCount + "건";
        if (budgetMillion != null && executedMillion != null) {
            s += " · 예산 " + million(budgetMillion) + " · 집행 " + million(executedMillion);
        }
        return s;
    }

    // ---------------------------------------------------------------- 집행 항목

    /** "가상 데이터 라벨링 용역은 지연입니다. 계획일 2026-10-31, 실집행 전. 증빙 누락 1건." */
    public static String paymentOne(String name, String status, LocalDate planned, LocalDate actual,
                                    BigDecimal plannedMillion, Integer evidenceMissing) {
        StringBuilder sb = new StringBuilder(name).append(josa(name, "은", "는")).append(' ')
            .append(paymentStatus(status)).append("입니다. 계획일 ").append(planned == null ? "미정" : planned.toString());
        sb.append(actual == null ? ", 실집행 전" : ", 실집행일 " + actual);
        if (plannedMillion != null) sb.append(", 계획금액 ").append(million(plannedMillion));
        sb.append('.');
        if (evidenceMissing != null) sb.append(evidenceMissing == 0 ? " 증빙 누락은 없습니다." : " 증빙 누락 " + evidenceMissing + "건.");
        return sb.toString();
    }

    public static String payments(String scope, int count, int delayed, int shown) {
        if (count == 0) return scope + "집행 항목이 없습니다.";
        String s = scope + "집행 항목 " + count + "건입니다";
        s += delayed > 0 ? "(지연 " + delayed + "건)." : ".";
        return s + more(count, shown);
    }

    public static String paymentSub(String status, LocalDate planned, LocalDate actual, BigDecimal plannedMillion) {
        String s = paymentStatus(status) + " · 계획 " + (planned == null ? "미정" : planned)
            + " · 실집행 " + (actual == null ? "—" : actual);
        return plannedMillion == null ? s : s + " · " + million(plannedMillion);
    }

    private static String more(int count, int shown) {
        return count > shown ? " 앞의 " + shown + "건만 보여 줍니다." : "";
    }
}
