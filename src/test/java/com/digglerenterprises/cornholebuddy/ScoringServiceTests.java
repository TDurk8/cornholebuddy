package com.digglerenterprises.cornholebuddy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.digglerenterprises.cornholebuddy.service.ScoringService;
import org.junit.jupiter.api.Test;

class ScoringServiceTests {
	private final ScoringService scoringService = new ScoringService();

	@Test
	void keepsScoreAtExactlyTwentyOne() {
		ScoringService.ScoreUpdate update = scoringService.applyPoints(18, 3);

		assertEquals(21, update.resultingScore());
		assertFalse(update.bustReset());
	}

	@Test
	void resetsScoreToFifteenWhenTurnGoesOverTwentyOne() {
		ScoringService.ScoreUpdate update = scoringService.applyPoints(20, 2);

		assertEquals(15, update.resultingScore());
		assertTrue(update.bustReset());
	}

	@Test
	void acceptsZeroPointsWithoutChangingScore() {
		ScoringService.ScoreUpdate update = scoringService.applyPoints(20, 0);

		assertEquals(20, update.resultingScore());
		assertFalse(update.bustReset());
	}

	@Test
	void rejectsNegativeScoresAndAwardedPoints() {
		assertThrows(IllegalArgumentException.class, () -> scoringService.applyPoints(-1, 1));
		assertThrows(IllegalArgumentException.class, () -> scoringService.applyPoints(10, -1));
	}
}