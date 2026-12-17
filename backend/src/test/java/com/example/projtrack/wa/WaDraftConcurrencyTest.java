package com.example.projtrack.wa;

import com.example.projtrack.TestcontainersConfiguration;
import com.example.projtrack.auth.domain.AppUser;
import com.example.projtrack.project.domain.Project;
import com.example.projtrack.wa.client.FakeWaClient;
import com.example.projtrack.wa.client.WaCardTxn;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.example.projtrack.support.AuthFixture.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 같은 거래를 동시에 기안하면 하나만 예약된다 (slice-wa.md §F-2 중복 차단, WA-c 완료 기준).
 * 동시 요청은 커밋된 데이터가 필요해 테스트 트랜잭션을 쓰지 않는다. 가상 사업·사번·금액만, 이름에 접미사.
 */
@SpringBootTest(properties = {"wa.client=fake", "wa.sync.enabled=false"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class WaDraftConcurrencyTest {

    @Autowired MockMvc mvc;
    @Autowired FakeWaClient fake;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager txManager;
    @PersistenceContext EntityManager em;

    @Test
    @DisplayName("같은 거래로 동시에 두 번 기안 예약하면 하나는 201, 하나는 400이고 기안은 1건이다")
    void concurrentCreate() throws Exception {
        fake.reset();
        String card = String.format("%04d", (int) (Math.abs(System.nanoTime()) % 9000) + 1000);
        Object[] made = new TransactionTemplate(txManager).execute(s -> {
            Project p = project(em, "가상 동시 기안 사업", "INTERNAL", "NORMAL", "D871");
            AppUser pm = activeUser(em, "cpm", "D871");
            pm.setEmpNo("VC-PM-" + pm.getUserId());
            member(em, p, pm, "PM");
            em.flush();
            return new Object[] {p.getProjectId(), pm.getUsername(), pm.getEmpNo()};
        });
        Long projectId = (Long) made[0];
        String pmName = (String) made[1];

        send(pmName, post("/api/v1/projects/{id}/wa/cards", projectId), "{\"last4\":\"" + card + "\",\"holderName\":\"가상 공용\"}");
        fake.add(WaCardTxn.of("CC" + card, card, null, null, LocalDate.now().minusDays(1), "가상 동시 상점",
            BigDecimal.valueOf(10_000), "결재완료", "VC-DOC-1"));
        mvc.perform(post("/api/v1/projects/{id}/wa/sync", projectId).with(user(pmName)).with(csrf()));
        Long txnId = jdbc.queryForObject("SELECT wa_txn_id FROM wa_transaction WHERE wa_key = ?", Long.class, "CC" + card);
        send(pmName, put("/api/v1/projects/{id}/wa/transactions/{t}", projectId, txnId), "{\"summary\":\"가상\",\"subItem\":\"가상\"}");
        String preview = mvc.perform(post("/api/v1/projects/{id}/wa/drafts/preview", projectId).with(user(pmName)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"txnIds\":[" + txnId + "]}"))
            .andReturn().getResponse().getContentAsString();
        String hash = preview.replaceAll(".*\"previewHash\":\"([0-9a-f]+)\".*", "$1");

        CountDownLatch start = new CountDownLatch(1);
        Callable<Integer> call = () -> {
            start.await();
            return mvc.perform(post("/api/v1/projects/{id}/wa/drafts", projectId).with(user(pmName)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"txnIds\":[" + txnId + "],\"previewHash\":\"" + hash + "\"}"))
                .andReturn().getResponse().getStatus();
        };
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> fs = new ArrayList<>();
            fs.add(pool.submit(call));
            fs.add(pool.submit(call));
            start.countDown();
            List<Integer> codes = new ArrayList<>();
            for (Future<Integer> f : fs) codes.add(f.get());
            assertThat(codes).containsExactlyInAnyOrder(201, 400);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM wa_evidence_draft WHERE project_id = ?", Long.class, projectId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT draft_id FROM wa_transaction WHERE wa_txn_id = ?", Long.class, txnId)).isNotNull();
    }

    private void send(String username, MockHttpServletRequestBuilder req, String body) throws Exception {
        int s = mvc.perform(req.with(user(username)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
            .andReturn().getResponse().getStatus();
        assertThat(s).isBetween(200, 299);
    }
}
