package com.digglerenterprises.cornholebuddy.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.digglerenterprises.cornholebuddy.dto.CourtStateResponse;
import com.digglerenterprises.cornholebuddy.dto.TurnRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

class ScoreboardServiceTests {
	private SingleConnectionDataSource dataSource;
	private ScoreboardRepository scoreboardRepository;
	private ScoreboardService scoreboardService;

	@BeforeEach
	void setUp() {
		dataSource = new SingleConnectionDataSource("jdbc:sqlite::memory:", true);
		scoreboardRepository = new ScoreboardRepository(new JdbcTemplate(dataSource));
		scoreboardService = new ScoreboardService(new ScoringService(), scoreboardRepository);
	}

	@AfterEach
	void tearDown() {
		dataSource.destroy();
	}

	@Test
	void appliesTeamTurnsAndUndoRestoresPreviousScores() {
		CourtStateResponse afterTeamA = submit("board-1", 1, "TEAM_A_TURN");
		CourtStateResponse afterTeamB = submit("board-1", 2, "TEAM_B_TURN");
		CourtStateResponse afterUndo = submit("board-1", 3, "UNDO_TURN");

		assertEquals(1, afterTeamA.teamAScore());
		assertEquals(1, afterTeamB.teamBScore());
		assertEquals(1, afterUndo.teamAScore());
		assertEquals(0, afterUndo.teamBScore());
	}

	@Test
	void duplicateEventDoesNotIncrementTheScoreTwice() {
		TurnRequest request = new TurnRequest("board-1", "board-1-1", 1, "TEAM_A_TURN", null);

		scoreboardService.handleTurn(request);
		CourtStateResponse duplicate = scoreboardService.handleTurn(request);

		assertEquals(1, duplicate.teamAScore());
	}

	@Test
	void heartbeatReportsTheControllerAsConnected() {
		CourtStateResponse state = scoreboardService.recordDeviceHeartbeat("board-1");

		assertEquals("board-1", state.controllingDeviceId());
		assertEquals(true, state.deviceConnected());
		assertEquals(false, state.deviceLastSeenAt() == null);
	}

	@Test
	void reportsDisconnectedWhenNoControllerHasCheckedIn() {
		CourtStateResponse state = scoreboardService.getCourtState("court-1");

		assertEquals(null, state.controllingDeviceId());
		assertEquals(false, state.deviceConnected());
	}

	@Test
	void scoreboardStateSurvivesServiceRecreation() {
		submit("board-1", 1, "TEAM_A_TURN");

		ScoreboardService restartedService = new ScoreboardService(new ScoringService(), scoreboardRepository);

		assertEquals(1, restartedService.getCourtState("court-1").teamAScore());
	}

	private CourtStateResponse submit(String deviceId, long sequence, String action) {
		return scoreboardService.handleTurn(new TurnRequest(
				deviceId,
				deviceId + "-" + sequence,
				sequence,
				action,
				null));
	}
}