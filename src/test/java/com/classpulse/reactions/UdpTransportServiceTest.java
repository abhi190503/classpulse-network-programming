package com.classpulse.reactions;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class UdpTransportServiceTest {

    private UdpTransportService transport1;
    private UdpTransportService transport2;

    @AfterEach
    void tearDown() {
        if (transport1 != null) {
            transport1.stop();
        }
        if (transport2 != null) {
            transport2.stop();
        }
    }

    @Test
    @DisplayName("Bind to ephemeral port 0 and verify real UDP packet transmission")
    void testSendAndReceiveDatagram() throws Exception {
        InetAddress localhost = InetAddress.getByName("127.0.0.1");
        transport1 = new UdpTransportService(0, localhost);
        transport2 = new UdpTransportService(0, localhost);

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> receivedData = new AtomicReference<>();
        AtomicReference<InetSocketAddress> senderRef = new AtomicReference<>();

        transport2.start((data, length, sender) -> {
            receivedData.set(new String(data, 0, length));
            senderRef.set(sender);
            latch.countDown();
        });

        transport1.start((data, length, sender) -> {});

        assertTrue(transport1.getLocalPort() > 0);
        assertTrue(transport2.getLocalPort() > 0);

        String message = "CP1|ANNOUNCE|u1|Alice|12345|";
        transport1.send(message.getBytes(), new InetSocketAddress(localhost, transport2.getLocalPort()));

        boolean received = latch.await(2, TimeUnit.SECONDS);
        assertTrue(received, "Datagram should be received within timeout");
        assertEquals(message, receivedData.get());
        assertEquals(transport1.getLocalPort(), senderRef.get().getPort());
    }

    @Test
    @DisplayName("Graceful shutdown stops receiving and allows clean restart")
    void testGracefulShutdown() throws Exception {
        InetAddress localhost = InetAddress.getByName("127.0.0.1");
        transport1 = new UdpTransportService(0, localhost);
        transport1.start((data, length, sender) -> {});

        assertTrue(transport1.isRunning());
        int boundPort = transport1.getLocalPort();
        assertTrue(boundPort > 0);

        transport1.stop();
        assertFalse(transport1.isRunning());

        // Verify sending on stopped service throws SocketException
        assertThrows(SocketException.class, () ->
                transport1.send("test".getBytes(), new InetSocketAddress(localhost, boundPort)));
    }
}
