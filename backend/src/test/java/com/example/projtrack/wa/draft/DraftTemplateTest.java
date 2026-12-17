package com.example.projtrack.wa.draft;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 증적 기안 템플릿 (slice-wa.md §F-3, 결정 C-11·C-33). 순수 단위 테스트, 가상 값만 */
class DraftTemplateTest {

    static final String OK = """
        <h1>{{사업명}} ({{과제번호}})</h1><p>{{기안일}}</p>
        <table>{{#거래}}<tr><td>{{비목}}</td><td>{{세목}}</td><td>{{거래일}}</td><td>{{가맹점}}</td><td>{{금액}}</td><td>{{적요}}</td><td>{{원결재번호}}</td></tr>{{/거래}}</table>
        <p>합계 {{합계금액}}</p>
        """;

    static DraftTemplate.Doc doc(String summary) {
        return new DraftTemplate.Doc("가상 사업", "FAKE-001", LocalDate.of(2026, 12, 17), List.of(
            new DraftTemplate.Row("가상 재료비", "시약", LocalDate.of(2026, 12, 3), "가상 상점", new BigDecimal("1234000"), summary, "FAKE-DOC-1"),
            new DraftTemplate.Row(null, "부품", LocalDate.of(2026, 12, 4), "가상 부품상", new BigDecimal("5000"), "부품", "FAKE-DOC-2")));
    }

    @Test
    @DisplayName("자리표시자를 채우고 거래 구간을 거래마다 반복한다. 금액은 원 단위 콤마, 날짜는 점")
    void render() {
        String html = DraftTemplate.parse("gov", OK).render(doc("가상 시약 구매"));
        assertThat(html).contains("<h1>가상 사업 (FAKE-001)</h1>", "<p>2026.12.17</p>",
            "<td>가상 재료비</td><td>시약</td><td>2026.12.03</td><td>가상 상점</td><td>1,234,000원</td><td>가상 시약 구매</td><td>FAKE-DOC-1</td>",
            "<td></td><td>부품</td>", "합계 1,239,000원");
        assertThat(html).doesNotContain("{{");
        assertThat(html.split("<tr>").length - 1).isEqualTo(2);
    }

    @Test
    @DisplayName("모든 값은 HTML 이스케이프한다 (적요에 태그·스크립트를 넣어도 실행되지 않는다)")
    void escapes() {
        String html = DraftTemplate.parse("gov", OK).render(doc("<script>alert('x')</script> & \"q\""));
        assertThat(html).doesNotContain("<script>")
            .contains("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt; &amp; &quot;q&quot;");
    }

    @Test
    @DisplayName("같은 입력이면 같은 HTML (미리보기 해시와 올린 본문이 같아야 한다)")
    void deterministic() {
        DraftTemplate t = DraftTemplate.parse("gov", OK);
        assertThat(t.render(doc("a"))).isEqualTo(t.render(doc("a")));
        assertThat(DraftTemplate.sha256(t.render(doc("a")))).hasSize(64).isNotEqualTo(DraftTemplate.sha256(t.render(doc("b"))));
        assertThat(t.label()).startsWith("gov:").hasSize("gov:".length() + 12);
    }

    @Test
    @DisplayName("모르는 자리표시자, 필수 자리표시자 누락, 반복 구간 밖 거래 값은 거부한다 (서버 시작 거부)")
    void invalid() {
        assertThatThrownBy(() -> DraftTemplate.parse("gov", OK.replace("{{기안일}}", "{{결재자}}")))
            .hasMessageContaining("결재자");
        assertThatThrownBy(() -> DraftTemplate.parse("gov", OK.replace("{{사업명}}", "")))
            .hasMessageContaining("사업명");
        assertThatThrownBy(() -> DraftTemplate.parse("gov", OK.replace("<td>{{원결재번호}}</td>", "")))
            .hasMessageContaining("원결재번호");
        assertThatThrownBy(() -> DraftTemplate.parse("gov", OK.replace("{{#거래}}", "").replace("{{/거래}}", "")))
            .hasMessageContaining("거래");
        assertThatThrownBy(() -> DraftTemplate.parse("gov", OK + "{{가맹점}}"))
            .hasMessageContaining("반복 구간");
    }
}
