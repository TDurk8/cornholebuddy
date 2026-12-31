package com.digglerenterprises.cornholebuddy.config;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class ScoreboardStartupLogger implements EnvironmentAware {
	private static final Logger logger = LoggerFactory.getLogger(ScoreboardStartupLogger.class);
	private Environment environment;

	@Override
	public void setEnvironment(Environment environment) {
		this.environment = environment;
	}

	@EventListener(ApplicationReadyEvent.class)
	public void logScoreboardUrls() {
		String port = environment.getProperty(
				"local.server.port",
				environment.getProperty("server.port", "8080"));
		String path = "/tv.html?court=1";

		logger.info("Scoreboard URL: http://localhost:{}{}", port, path);
		Set<String> addresses = getLanIpv4Addresses();
		if (addresses.isEmpty()) {
			logger.warn("No active LAN IPv4 address found; connect the laptop to the event network to browse from a TV");
			return;
		}

		for (String address : addresses) {
			logger.info("Scoreboard LAN URL: http://{}:{}{}", address, port, path);
		}
	}

	private Set<String> getLanIpv4Addresses() {
		Set<String> addresses = new LinkedHashSet<>();	
		try {
			Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
			while (interfaces != null && interfaces.hasMoreElements()) {
				NetworkInterface networkInterface = interfaces.nextElement();
				if (!networkInterface.isUp() || networkInterface.isLoopback()) {
					continue;
				}

				Enumeration<InetAddress> interfaceAddresses = networkInterface.getInetAddresses();
				while (interfaceAddresses.hasMoreElements()) {
					InetAddress address = interfaceAddresses.nextElement();
					if (address instanceof Inet4Address && address.isSiteLocalAddress()) {
						addresses.add(address.getHostAddress());
					}
				}
			}
		} catch (SocketException exception) {
			logger.warn("Could not enumerate LAN addresses for scoreboard URL", exception);
		}

		return addresses;
	}
}