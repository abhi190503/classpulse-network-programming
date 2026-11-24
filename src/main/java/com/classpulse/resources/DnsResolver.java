package com.classpulse.resources;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;

/** Resolves hostnames using the standard Java DNS APIs. */
public final class DnsResolver {
    private final HostnameLookup hostnameLookup;

    public DnsResolver() {
        this(InetAddress::getAllByName);
    }

    DnsResolver(HostnameLookup hostnameLookup) {
        this.hostnameLookup = hostnameLookup;
    }

    public DnsResolution resolve(String hostname) throws UnknownHostException {
        return new DnsResolution(hostname, Arrays.asList(hostnameLookup.lookup(hostname)));
    }

    @FunctionalInterface
    interface HostnameLookup {
        InetAddress[] lookup(String hostname) throws UnknownHostException;
    }
}
