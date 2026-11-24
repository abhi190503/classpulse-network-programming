package com.classpulse.resources;

import java.net.InetAddress;
import java.util.List;

/** The real addresses returned by a DNS lookup for one hostname. */
public record DnsResolution(String hostname, List<InetAddress> addresses) {
    public DnsResolution {
        addresses = List.copyOf(addresses);
    }
}
