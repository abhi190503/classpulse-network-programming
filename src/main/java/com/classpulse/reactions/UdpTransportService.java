package com.classpulse.reactions;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Low-level UDP datagram transport service utilizing {@link DatagramSocket} and {@link DatagramPacket}.
 */
public class UdpTransportService {

    private final int requestedPort;
    private final InetAddress bindAddress;
    private volatile DatagramSocket socket;
    private volatile Thread receiverThread;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private PacketReceiverCallback receiverCallback;

    public interface PacketReceiverCallback {
        void onPacketReceived(byte[] data, int length, InetSocketAddress senderAddress);
    }

    public UdpTransportService(int requestedPort) {
        this(requestedPort, null);
    }

    public UdpTransportService(int requestedPort, InetAddress bindAddress) {
        this.requestedPort = requestedPort;
        this.bindAddress = bindAddress;
    }

    public synchronized void start(PacketReceiverCallback callback) throws SocketException {
        if (running.get()) {
            return;
        }
        this.receiverCallback = Objects.requireNonNull(callback, "callback cannot be null");

        DatagramSocket newSocket = null;
        try {
            if (bindAddress != null) {
                newSocket = new DatagramSocket(new InetSocketAddress(bindAddress, requestedPort));
            } else {
                newSocket = new DatagramSocket(requestedPort);
            }

            // Set socket timeout so receive() periodically unblocks to check running state
            newSocket.setSoTimeout(1000);
            this.socket = newSocket;
        } catch (SocketException e) {
            if (newSocket != null) {
                newSocket.close();
            }
            throw e;
        }
        this.running.set(true);

        this.receiverThread = new Thread(this::receiveLoop, "UdpTransport-Receiver-" + getLocalPort());
        this.receiverThread.setDaemon(true);
        this.receiverThread.start();
    }

    private void receiveLoop() {
        byte[] buffer = new byte[ReactionConstants.MAX_PACKET_BYTES + 128];

        try {
            while (running.get() && socket != null && !socket.isClosed()) {
                try {
                    DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                    socket.receive(packet);

                    if (receiverCallback != null) {
                        InetSocketAddress senderAddress = (InetSocketAddress) packet.getSocketAddress();
                        byte[] copy = new byte[packet.getLength()];
                        System.arraycopy(packet.getData(), packet.getOffset(), copy, 0, packet.getLength());
                        receiverCallback.onPacketReceived(copy, copy.length, senderAddress);
                    }
                } catch (SocketTimeoutException e) {
                    // Normal timeout to allow checking running flag; continue loop
                } catch (SocketException e) {
                    break;
                } catch (IOException e) {
                    if (!running.get() || socket.isClosed()) {
                        break;
                    }
                }
            }
        } finally {
            running.set(false);
            DatagramSocket currentSocket = socket;
            if (currentSocket != null && !currentSocket.isClosed()) {
                currentSocket.close();
            }
        }
    }

    public void send(byte[] data, InetSocketAddress destination) throws IOException {
        Objects.requireNonNull(data, "data cannot be null");
        Objects.requireNonNull(destination, "destination cannot be null");

        if (!running.get() || socket == null || socket.isClosed()) {
            throw new SocketException("UDP transport is not running or socket is closed");
        }

        DatagramPacket packet = new DatagramPacket(
                data,
                data.length,
                destination.getAddress(),
                destination.getPort()
        );
        socket.send(packet);
    }

    public synchronized void stop() {
        running.set(false);

        if (socket != null && !socket.isClosed()) {
            socket.close();
        }

        if (receiverThread != null && receiverThread.isAlive()) {
            receiverThread.interrupt();
            try {
                receiverThread.join(1000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public boolean isRunning() {
        return running.get() && socket != null && !socket.isClosed();
    }

    public int getLocalPort() {
        return socket != null ? socket.getLocalPort() : -1;
    }

    public InetAddress getLocalAddress() {
        return socket != null ? socket.getLocalAddress() : null;
    }
}
