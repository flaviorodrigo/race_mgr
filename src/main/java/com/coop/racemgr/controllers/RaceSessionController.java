package com.coop.racemgr.controllers;

import com.coop.racemgr.RacemgrApplication;
import com.coop.racemgr.audit.AuditLog;
import com.coop.racemgr.gameserver.GameServerProxy;
import com.coop.racemgr.model.RaceSession;
import com.coop.racemgr.model.ScoringConfig;
import com.coop.racemgr.notify.DiscordNotifier;
import com.coop.racemgr.repositories.RaceSessionRepository;
import com.coop.racemgr.utils.RacemgrUtils;
import lombok.Data;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;

@RestController
public class RaceSessionController {
    @Autowired
    private RaceSessionRepository raceSessionRepository;

    @Autowired
    private AuditLog auditLog;

    @Autowired(required = false)
    private DiscordNotifier discordNotifier;

    private GameServerProxy gameServerProxy = new GameServerProxy();

    private static final int MAX_PAGE_SIZE = 1000;

    private static final Logger logger = LogManager.getLogger(RacemgrApplication.class);

    @Data
    public static class RaceSessionRequest {
        private String name;
        private ArrayList<String> raceRotationIds = new ArrayList<String>();
        private Long updated;
        private Boolean active;
        // Optional on create and update. On update, absent means "leave the scoring as it is".
        private ScoringConfig scoring;
    }

    @Data
    public static class CloseSessionRequest {
        private String winnerName;
        private Integer winnerPoints;
        private List<DiscordNotifier.HumanStanding> humanStandings;
    }

    // The built-in formula is stored as "no scoring" so old and new sessions look the same
    private static ScoringConfig normalizedScoring(ScoringConfig scoring) {
        return scoring == null || scoring.isPlainDefault() ? null : scoring;
    }

    /** ADMIN ENDPOINTS **/

    @PostMapping("/api/v1/admin/race/session")
    public ResponseEntity<Object> raceSession(@RequestBody RaceSessionRequest request, Authentication authentication) {
        try {
            var scoringProblem = request.scoring == null ? null : request.scoring.validate();
            if (scoringProblem != null) {
                return ResponseHandler.generateResponse(scoringProblem, HttpStatus.BAD_REQUEST, null);
            }

            // If successfully written, save this config in the db history
            var raceSession = new RaceSession(request.name, request.raceRotationIds);
            raceSession.setScoring(normalizedScoring(request.scoring));
            raceSessionRepository.save(raceSession);
            auditLog.record(authentication.getName(), "session created", request.name);
            return ResponseHandler.generateResponse("Successfully created race session!", HttpStatus.OK, raceSession);
        } catch (Exception e) {
            logger.error(e);
            return ResponseHandler.generateResponse("Request failed", HttpStatus.MULTI_STATUS, null);
        }
    }

    @PutMapping("/api/v1/admin/race/session/{id}")
    public ResponseEntity<Object> updateRaceSession(@RequestBody RaceSessionRequest request, @PathVariable String id, Authentication authentication) {
        var rs = raceSessionRepository.findItemById(id);
        if (rs == null) {
            return ResponseHandler.generateResponse("Race session not found!", HttpStatus.NOT_FOUND, null);
        }

        var scoringProblem = request.scoring == null ? null : request.scoring.validate();
        if (scoringProblem != null) {
            return ResponseHandler.generateResponse(scoringProblem, HttpStatus.BAD_REQUEST, null);
        }

        try {
            rs.setName(request.name);
            rs.setRaceRotationIds(request.raceRotationIds);
            if (request.scoring != null) {
                rs.setScoring(normalizedScoring(request.scoring));
            }
            rs.setUpdated(System.currentTimeMillis());
            raceSessionRepository.save(rs);
            auditLog.record(authentication.getName(), request.scoring == null ? "session updated" : "session scoring changed", rs.getName());
            return ResponseHandler.generateResponse("Successfully updated race session!", HttpStatus.OK, null);
        } catch (Exception e) {
            logger.error(e);
            return ResponseHandler.generateResponse("Request failed", HttpStatus.MULTI_STATUS, null);
        }
    }

    @DeleteMapping("/api/v1/admin/race/session/{id}")
    public ResponseEntity<Object> deleteRaceSession(@PathVariable String id, Authentication authentication) {
        var rs = raceSessionRepository.findItemById(id);
        if (rs == null) {
            return ResponseHandler.generateResponse("Race session not found!", HttpStatus.NOT_FOUND, null);
        }

        try {
            rs.setActive(false);
            rs.setUpdated(System.currentTimeMillis());
            raceSessionRepository.save(rs);
            auditLog.record(authentication.getName(), "session deleted", rs.getName());
            return ResponseHandler.generateResponse("Successfully deleted race session!", HttpStatus.OK, null);
        } catch (Exception e) {
            logger.error(e);
            return ResponseHandler.generateResponse("Request failed", HttpStatus.MULTI_STATUS, null);
        }
    }

    @PostMapping("/api/v1/admin/race/session/{id}/close")
    public ResponseEntity<Object> closeRaceSession(
            @PathVariable String id,
            @RequestBody(required = false) CloseSessionRequest request,
            Authentication authentication) {
        var rs = raceSessionRepository.findItemById(id);
        if (rs == null) {
            return ResponseHandler.generateResponse("Race session not found!", HttpStatus.NOT_FOUND, null);
        }

        try {
            long now = System.currentTimeMillis();
            String winner = request != null && request.winnerName != null && !request.winnerName.isBlank()
                    ? request.winnerName.trim() : null;
            Integer pts = winner != null && request != null ? request.winnerPoints : null;
            rs.setClosed(true);
            rs.setClosedAt(now);
            rs.setWinnerName(winner);
            rs.setWinnerPoints(pts);
            rs.setUpdated(now);
            raceSessionRepository.save(rs);
            auditLog.record(authentication.getName(), "session closed",
                    rs.getName() + (winner != null ? " -> " + winner : ""));
            if (discordNotifier != null) {
                discordNotifier.sessionClosed(
                        rs.getName(),
                        winner,
                        pts,
                        request != null && request.humanStandings != null ? request.humanStandings : List.of());
            }
            return ResponseHandler.generateResponse("Successfully closed race session!", HttpStatus.OK, rs);
        } catch (Exception e) {
            logger.error(e);
            return ResponseHandler.generateResponse("Request failed", HttpStatus.MULTI_STATUS, null);
        }
    }

    @PostMapping("/api/v1/admin/race/session/{id}/reopen")
    public ResponseEntity<Object> reopenRaceSession(@PathVariable String id, Authentication authentication) {
        var rs = raceSessionRepository.findItemById(id);
        if (rs == null) {
            return ResponseHandler.generateResponse("Race session not found!", HttpStatus.NOT_FOUND, null);
        }

        try {
            rs.setClosed(false);
            rs.setClosedAt(null);
            rs.setWinnerName(null);
            rs.setWinnerPoints(null);
            rs.setUpdated(System.currentTimeMillis());
            raceSessionRepository.save(rs);
            auditLog.record(authentication.getName(), "session reopened", rs.getName());
            return ResponseHandler.generateResponse("Successfully reopened race session!", HttpStatus.OK, rs);
        } catch (Exception e) {
            logger.error(e);
            return ResponseHandler.generateResponse("Request failed", HttpStatus.MULTI_STATUS, null);
        }
    }

    /** PUBLIC ENDPOINTS **/

    @GetMapping("/api/v1/race/session/{id}")
    public ResponseEntity<Object> raceSessionDetails(@PathVariable String id) {
        var rs = raceSessionRepository.findItemById(id);
        if (rs == null) {
            return ResponseHandler.generateResponse("Race session not found!", HttpStatus.NOT_FOUND, null);
        } else {
            return ResponseHandler.generateResponse("Race session details", HttpStatus.OK, rs);
        }
    }

    @GetMapping("/api/v1/race/session")
    public ResponseEntity<Object> raceSessionList(@RequestParam(defaultValue = "0") Integer page, @RequestParam(defaultValue = "10") Integer limit) {
        Pageable paging = RacemgrUtils.boundedPageRequest(page, limit, MAX_PAGE_SIZE);
        try {
            var raceSessions = raceSessionRepository.findAll(paging);
            return ResponseHandler.generateResponse("Race session list", HttpStatus.OK, PageResponse.of(raceSessions));
        } catch (Exception e) {
            logger.error(e);
            return ResponseHandler.generateResponse("Request failed", HttpStatus.MULTI_STATUS, null);
        }
    }
}
