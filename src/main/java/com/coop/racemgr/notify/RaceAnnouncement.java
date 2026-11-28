package com.coop.racemgr.notify;

import com.coop.racemgr.model.Race;
import com.coop.racemgr.utils.RacemgrUtils;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Works out whether a freshly imported race is worth announcing, and what to say about it. */
public final class RaceAnnouncement {
    // Importing history after a restart must not announce old races
    static final long RECENT_SECONDS = 30 * 60;

    private RaceAnnouncement() {}

    public record Prepared(String raceId, String trackId, List<DiscordNotifier.Result> results,
                           List<LapChartRenderer.DriverSeries> humanLaps) {}

    public static Optional<Prepared> prepare(Race race, long nowEpochSeconds) {
        if (!Boolean.TRUE.equals(race.getFinished()) || race.getStages() == null || race.getEnd_time() == null) {
            return Optional.empty();
        }

        long end;
        try {
            end = Long.parseLong(race.getEnd_time().trim());
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
        if (nowEpochSeconds - end > RECENT_SECONDS) {
            return Optional.empty();
        }

        JsonNode race1 = RacemgrUtils.JSON.valueToTree(race.getStages()).path("race1");
        JsonNode results = race1.path("results");
        if (!results.isArray() || results.isEmpty()) {
            return Optional.empty();
        }

        List<DiscordNotifier.Result> parsed = new ArrayList<>();
        java.util.Set<String> humanNames = new java.util.LinkedHashSet<>();
        boolean anyHuman = false;
        boolean anyHumanFinished = false;
        for (JsonNode r : results) {
            JsonNode attributes = r.path("attributes");
            if (r.path("name").isMissingNode() || !attributes.path("RacePosition").isNumber()) {
                continue;
            }
            String driverName = r.path("name").asString();
            if (r.path("is_player").isBoolean() && r.path("is_player").asBoolean()) {
                anyHuman = true;
                humanNames.add(driverName);
                String state = attributes.path("State").asString("");
                if (!isDnf(state)) {
                    anyHumanFinished = true;
                }
            }
            Long fastest = attributes.path("FastestLapTime").isNumber() ? attributes.path("FastestLapTime").asLong() : null;
            parsed.add(new DiscordNotifier.Result(driverName, attributes.path("RacePosition").asInt(), fastest));
        }
        if (parsed.isEmpty() || (anyHuman && !anyHumanFinished)) {
            return Optional.empty();
        }

        List<LapChartRenderer.DriverSeries> humanLaps = extractHumanLaps(race1.path("drivers"), humanNames);
        JsonNode trackId = RacemgrUtils.JSON.valueToTree(race.getSetup() == null ? java.util.Map.of() : race.getSetup()).path("TrackId");
        return Optional.of(new Prepared(race.getRace_id(), trackId.isMissingNode() ? null : trackId.asString(), parsed, humanLaps));
    }

    private static List<LapChartRenderer.DriverSeries> extractHumanLaps(JsonNode drivers, java.util.Set<String> humanNames) {
        if (!drivers.isArray() || humanNames.isEmpty()) {
            return List.of();
        }
        List<Long> allValidTimes = new ArrayList<>();
        for (JsonNode d : drivers) {
            if (!humanNames.contains(d.path("name").asString(""))) {
                continue;
            }
            JsonNode laps = d.path("laps");
            if (!laps.isArray()) {
                continue;
            }
            for (JsonNode l : laps) {
                if (l.path("valid").asBoolean(false) && l.path("time").isNumber() && l.path("time").asLong() > 0) {
                    allValidTimes.add(l.path("time").asLong());
                }
            }
        }
        if (allValidTimes.isEmpty()) {
            return List.of();
        }
        allValidTimes.sort(Long::compareTo);
        long median = allValidTimes.get(allValidTimes.size() / 2);
        long limit = Math.round(median * 1.12);

        List<LapChartRenderer.DriverSeries> out = new ArrayList<>();
        for (JsonNode d : drivers) {
            String name = d.path("name").asString("");
            if (!humanNames.contains(name)) {
                continue;
            }
            JsonNode laps = d.path("laps");
            if (!laps.isArray()) {
                continue;
            }
            List<LapChartRenderer.LapPoint> pts = new ArrayList<>();
            for (JsonNode l : laps) {
                if (!l.path("valid").asBoolean(false) || !l.path("time").isNumber()) {
                    continue;
                }
                long t = l.path("time").asLong();
                if (t <= 0 || t > limit) {
                    continue;
                }
                int lapNo = l.path("lap").asInt(0);
                Integer pos = l.path("position").isNumber() ? l.path("position").asInt() : null;
                if (lapNo > 0) {
                    pts.add(new LapChartRenderer.LapPoint(lapNo, t, pos));
                }
            }
            if (!pts.isEmpty()) {
                out.add(new LapChartRenderer.DriverSeries(name, pts));
            }
        }
        return out;
    }

    private static boolean isDnf(String state) {
        return "Retired".equalsIgnoreCase(state)
                || "DNF".equalsIgnoreCase(state)
                || "Disqualified".equalsIgnoreCase(state)
                || "InGarage".equalsIgnoreCase(state);
    }
}
