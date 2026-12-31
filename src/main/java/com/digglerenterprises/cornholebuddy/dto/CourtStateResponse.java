package com.digglerenterprises.cornholebuddy.dto;

public record CourtStateResponse(
		String courtId,
		String gameId,
		String teamAName,
		String teamBName,
		int teamAScore,
		int teamBScore,
		String winner,
		String lastAction,
		String updatedAt,
		String controllingDeviceId,
		boolean deviceConnected,
		String deviceLastSeenAt) {
}