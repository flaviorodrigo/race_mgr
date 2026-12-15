package com.coop.racemgr.controllers;

import com.coop.racemgr.audit.AuditLog;
import com.coop.racemgr.model.RaceMgrConfig;
import com.coop.racemgr.model.RaceSession;
import com.coop.racemgr.repositories.RaceMgrConfigRepository;
import com.coop.racemgr.repositories.RaceSessionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RaceMgrConfigControllerTest {
    @Test
    void activatingSessionAndRotationLinksRotationToSession() {
        var configRepo = mock(RaceMgrConfigRepository.class);
        var sessionRepo = mock(RaceSessionRepository.class);
        var auditLog = mock(AuditLog.class);

        when(configRepo.findItemById("1")).thenReturn(new RaceMgrConfig("old-s", "old-r"));
        var session = new RaceSession("Marcelo Celebration", new ArrayList<>());
        session.setId("sess-1");
        when(sessionRepo.findItemById("sess-1")).thenReturn(session);

        var controller = new RaceMgrConfigController();
        ReflectionTestUtils.setField(controller, "raceMgrConfigRepository", configRepo);
        ReflectionTestUtils.setField(controller, "raceSessionRepository", sessionRepo);
        ReflectionTestUtils.setField(controller, "auditLog", auditLog);

        var req = new RaceMgrConfigController.RaceMgrConfigRequest();
        req.setActiveRaceSessionId("sess-1");
        req.setActiveRaceRotationId("rot-1");

        var resp = controller.updateRaceMgrConfigDetails(req, new UsernamePasswordAuthenticationToken("admin", "pw"));

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(session.getRaceRotationIds()).containsExactly("rot-1");
        verify(sessionRepo).save(session);
    }

    @Test
    void activatingDoesNotDuplicateExistingRotationOrTouchSinglePlayer() {
        var configRepo = mock(RaceMgrConfigRepository.class);
        var sessionRepo = mock(RaceSessionRepository.class);
        var auditLog = mock(AuditLog.class);

        when(configRepo.findItemById("1")).thenReturn(new RaceMgrConfig("s", "r"));
        var alreadyLinked = new RaceSession("GT", new ArrayList<>(List.of("rot-1")));
        alreadyLinked.setId("sess-1");
        when(sessionRepo.findItemById("sess-1")).thenReturn(alreadyLinked);

        var controller = new RaceMgrConfigController();
        ReflectionTestUtils.setField(controller, "raceMgrConfigRepository", configRepo);
        ReflectionTestUtils.setField(controller, "raceSessionRepository", sessionRepo);
        ReflectionTestUtils.setField(controller, "auditLog", auditLog);

        var req = new RaceMgrConfigController.RaceMgrConfigRequest();
        req.setActiveRaceSessionId("sess-1");
        req.setActiveRaceRotationId("rot-1");

        controller.updateRaceMgrConfigDetails(req, new UsernamePasswordAuthenticationToken("admin", "pw"));
        verify(sessionRepo, never()).save(any());

        var sp = new RaceSession("McRod Single Player", new ArrayList<>());
        sp.setId("sp-1");
        sp.setSinglePlayer(true);
        when(sessionRepo.findItemById("sp-1")).thenReturn(sp);
        req.setActiveRaceSessionId("sp-1");

        controller.updateRaceMgrConfigDetails(req, new UsernamePasswordAuthenticationToken("admin", "pw"));
        assertThat(sp.getRaceRotationIds()).isEmpty();
        verify(sessionRepo, never()).save(sp);
    }
}
