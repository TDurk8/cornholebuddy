package com.digglerenterprises.cornholebuddy.service;

import org.springframework.stereotype.Service;

@Service
public class ScoringService {
	private static final int WINNING_SCORE = 21;
	private static final int BUST_RESET_SCORE = 15;

	public ScoreUpdate applyPoints(int currentScore, int pointsAwarded) {
		if (currentScore < 0) {
			throw new IllegalArgumentException("Current score cannot be negative");
		}
		if (pointsAwarded < 0) {
			throw new IllegalArgumentException("Points awarded cannot be negative");
		}

		int scoreAfterTurn = Math.addExact(currentScore, pointsAwarded);
		boolean bustReset = scoreAfterTurn > WINNING_SCORE;
		int resultingScore = bustReset ? BUST_RESET_SCORE : scoreAfterTurn;

		return new ScoreUpdate(currentScore, pointsAwarded, resultingScore, bustReset);
	}

	public record ScoreUpdate(int previousScore, int pointsAwarded, int resultingScore, boolean bustReset) {
	}
}