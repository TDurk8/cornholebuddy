package com.digglerenterprises.cornholebuddy.service;

import com.digglerenterprises.cornholebuddy.dto.CourtStateResponse;
import com.digglerenterprises.cornholebuddy.dto.TurnRequest;
import java.time.Instant;
import java.time.Duration;
import java.util.ArrayDeque;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ScoreboardService {
	private static final String COURT_ID = "court-1";
	private static final String GAME_ID = "game-101";
	private static final Duration DEVICE_CONNECTED_WINDOW = Duration.ofSeconds(15);

	private final ScoringService scoringService;
	private final ScoreboardRepository scoreboardRepository;

	public ScoreboardService(ScoringService scoringService, ScoreboardRepository scoreboardRepository) {
		this.scoringService = scoringService;
		this.scoreboardRepository = scoreboardRepository;
	}

	@Transactional
	public synchronized CourtStateResponse handleTurn(TurnRequest request) {
		validateRequest(request);
		recordDeviceContact(request.deviceId());
		if (scoreboardRepository.hasProcessedEvent(request.deviceId(), request.eventId())) {
			return currentState();
		}

		long previousSequence = scoreboardRepository.getLastSequence(request.deviceId());
		if (request.seqNo() <= previousSequence) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Sequence number must increase per device");
		}

		ScoreboardRepository.State state = scoreboardRepository.getState();
		int teamAScore = state.teamAScore();
		int teamBScore = state.teamBScore();
		ArrayDeque<ScoreboardRepository.ScorePair> undoHistory = new ArrayDeque<>(scoreboardRepository.getUndoHistory());
		switch (request.action()) {
			case "TEAM_A_TURN" -> {
				undoHistory.push(new ScoreboardRepository.ScorePair(teamAScore, teamBScore));
				teamAScore = scoringService.applyPoints(teamAScore, 1).resultingScore();
			}
			case "TEAM_B_TURN" -> {
				undoHistory.push(new ScoreboardRepository.ScorePair(teamAScore, teamBScore));
				teamBScore = scoringService.applyPoints(teamBScore, 1).resultingScore();
			}
			case "UNDO_TURN" -> {
				if (!undoHistory.isEmpty()) {
					ScoreboardRepository.ScorePair previous = undoHistory.pop();
					teamAScore = previous.teamAScore();
					teamBScore = previous.teamBScore();
				}
			}
			default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported turn action");
		}

		String updatedAt = Instant.now().toString();
		scoreboardRepository.updateScores(teamAScore, teamBScore, request.action(), updatedAt);
		scoreboardRepository.replaceUndoHistory(undoHistory);
		scoreboardRepository.recordProcessedEvent(request.deviceId(), request.eventId(), request.seqNo());
		return currentState();
	}

	@Transactional
	public synchronized CourtStateResponse recordDeviceHeartbeat(String deviceId) {
		if (isBlank(deviceId)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Device ID is required");
		}
		recordDeviceContact(deviceId);
		return currentState();
	}

	public synchronized CourtStateResponse getCourtState(String courtId) {
		if (!COURT_ID.equals(courtId)) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Court not found");
		}
		return currentState();
	}

	private void validateRequest(TurnRequest request) {
		if (request == null
				|| isBlank(request.deviceId())
				|| isBlank(request.eventId())
				|| isBlank(request.action())
				|| request.seqNo() <= 0) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid turn event");
		}
	}

	private boolean isBlank(String value) {
		return value == null || value.isBlank();
	}

	private void recordDeviceContact(String deviceId) {
		scoreboardRepository.updateDeviceContact(deviceId, Instant.now().toString());
	}

	private CourtStateResponse currentState() {
		ScoreboardRepository.State state = scoreboardRepository.getState();
		Instant deviceLastSeenAt = state.deviceLastSeenAt() == null ? null : Instant.parse(state.deviceLastSeenAt());
		int teamAScore = state.teamAScore();
		int teamBScore = state.teamBScore();
		String winner = teamAScore == 21 ? "Team A" : teamBScore == 21 ? "Team B" : null;
		boolean deviceConnected = deviceLastSeenAt != null
				&& !deviceLastSeenAt.plus(DEVICE_CONNECTED_WINDOW).isBefore(Instant.now());
		return new CourtStateResponse(
				COURT_ID,
				GAME_ID,
				"Team A",
				"Team B",
				teamAScore,
				teamBScore,
				winner,
				state.lastAction(),
				state.updatedAt(),
				state.controllingDeviceId(),
				deviceConnected,
				deviceLastSeenAt == null ? null : deviceLastSeenAt.toString());
	}
}