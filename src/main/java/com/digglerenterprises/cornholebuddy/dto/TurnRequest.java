package com.digglerenterprises.cornholebuddy.dto;

public record TurnRequest(String deviceId, String eventId, long seqNo, String action, Long pressedAt) {
}