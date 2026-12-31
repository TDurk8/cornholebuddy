package com.digglerenterprises.cornholebuddy.controller;

import com.digglerenterprises.cornholebuddy.dto.CourtStateResponse;
import com.digglerenterprises.cornholebuddy.dto.DeviceHeartbeatRequest;
import com.digglerenterprises.cornholebuddy.dto.TurnRequest;
import com.digglerenterprises.cornholebuddy.service.ScoreboardService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class TurnController {
	private final ScoreboardService scoreboardService;

	public TurnController(ScoreboardService scoreboardService) {
		this.scoreboardService = scoreboardService;
	}

	@PostMapping("/turns")
	public CourtStateResponse submitTurn(@RequestBody TurnRequest request) {
		return scoreboardService.handleTurn(request);
	}

	@PostMapping("/devices/heartbeat")
	public CourtStateResponse deviceHeartbeat(@RequestBody DeviceHeartbeatRequest request) {
		return scoreboardService.recordDeviceHeartbeat(request.deviceId());
	}

	@GetMapping("/courts/{courtId}/state")
	public CourtStateResponse getCourtState(@PathVariable String courtId) {
		return scoreboardService.getCourtState(courtId);
	}
}