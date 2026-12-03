package net.objecthunter.smegshots.user;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Where this backend can be reached: bound port plus the host's non-loopback addresses. */
@Component
public class ServerAddresses {

    private volatile int port;

    @EventListener
    public void onWebServerStarted(final WebServerInitializedEvent event) {
        port = event.getWebServer().getPort();
    }

    public StatsDto.ServerInfo describe() {
        return new StatsDto.ServerInfo(hostname(), port, addresses());
    }

    private static String hostname() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (final UnknownHostException e) {
            return null;
        }
    }

    private static List<String> addresses() {
        final List<String> ipv4 = new ArrayList<>();
        final List<String> ipv6 = new ArrayList<>();
        try {
            for (final NetworkInterface iface : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!iface.isUp() || iface.isLoopback()) {
                    continue;
                }
                for (final InetAddress address : Collections.list(iface.getInetAddresses())) {
                    if (address.isLoopbackAddress() || address.isLinkLocalAddress()) {
                        continue;
                    }
                    (address instanceof Inet4Address ? ipv4 : ipv6).add(address.getHostAddress());
                }
            }
        } catch (final SocketException e) {
            return List.of();
        }
        ipv4.addAll(ipv6);
        return List.copyOf(ipv4);
    }
}
