package com.coop.racemgr.controllers;

import com.coop.racemgr.audit.AuditLog;
import com.coop.racemgr.model.RaceSession;
import com.coop.racemgr.notify.DiscordNotifier;
import com.coop.racemgr.repositories.RaceSessionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RaceSessionControllerTest {
    @Test
    void closeAndReopenSessionUpdatesClosedStateAndWinner() {
        var repo = mock(RaceSessionRepository.class);
        var auditLog = mock(AuditLog.class);
        var discord = mock(DiscordNotifier.class);

        var session = new RaceSession("Marcelo Celebration", new ArrayList<>());
        session.setId("sess-1");
        when(repo.findItemById("sess-1")).thenReturn(session);

        var controller = new RaceSessionController();
        ReflectionTestUtils.setField(controller, "raceSessionRepository", repo);
        ReflectionTestUtils.setField(controller, "auditLog", auditLog);
        ReflectionTestUtils.setField(controller, "discordNotifier", discord);

        var req = new RaceSessionController.CloseSessionRequest();
        req.setWinnerName("McRod");
        req.setWinnerPoints(75);
        var humans = java.util.List.of(new DiscordNotifier.HumanStanding("McRod", 1, 75, 3, 3, 3));
        req.setHumanStandings(humans);
        var auth = new UsernamePasswordAuthenticationToken("admin", "pw");

        var closeResp = controller.closeRaceSession("sess-1", req, auth);
        assertThat(closeResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(session.getClosed()).isTrue();
        assertThat(session.getClosedAt()).isNotNull();
        assertThat(session.getWinnerName()).isEqualTo("McRod");
        assertThat(session.getWinnerPoints()).isEqualTo(75);
        verify(auditLog).record("admin", "session closed", "Marcelo Celebration -> McRod");
        verify(discord).sessionClosed("Marcelo Celebration", "McRod", 75, humans);

        var reopenResp = controller.reopenRaceSession("sess-1", auth);
        assertThat(reopenResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(session.getClosed()).isFalse();
        assertThat(session.getClosedAt()).isNull();
        assertThat(session.getWinnerName()).isNull();
        assertThat(session.getWinnerPoints()).isNull();
        verify(auditLog).record("admin", "session reopened", "Marcelo Celebration");
    }

    @Test
    void closeMissingSessionReturnsNotFound() {
        var repo = mock(RaceSessionRepository.class);
        var controller = new RaceSessionController();
        ReflectionTestUtils.setField(controller, "raceSessionRepository", repo);
        ReflectionTestUtils.setField(controller, "auditLog", mock(AuditLog.class));

        var resp = controller.closeRaceSession("missing", null, new UsernamePasswordAuthenticationToken("admin", "pw"));
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
