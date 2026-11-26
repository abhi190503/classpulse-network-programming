package com.classpulse.quiz;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Built-in question bank for network programming quizzes.
 */
public final class QuizBank {

    private QuizBank() {
        // Utility class
    }

    /**
     * Returns a default set of multiple-choice computer networking questions.
     */
    public static List<QuizQuestion> defaultQuestions() {
        List<QuizQuestion> questions = new ArrayList<>();

        questions.add(new QuizQuestion(
                1,
                "Which OSI layer is responsible for end-to-end communication, port addressing, and flow control?",
                List.of("A) Network Layer", "B) Data Link Layer", "C) Transport Layer", "D) Application Layer"),
                2, // C
                "The Transport layer (Layer 4) manages end-to-end communication using ports."
        ));

        questions.add(new QuizQuestion(
                2,
                "Which transport protocol is connection-oriented, reliable, and guarantees in-order delivery?",
                List.of("A) UDP", "B) TCP", "C) ICMP", "D) ARP"),
                1, // B
                "TCP uses handshakes, acknowledgments, and sequence numbers to ensure reliable ordered delivery."
        ));

        questions.add(new QuizQuestion(
                3,
                "What default TCP port is assigned for ClassPulse Multithreaded Quiz in ARCHITECTURE.md?",
                List.of("A) 5001", "B) 5002", "C) 5003", "D) 5005"),
                2, // C
                "Port 5003 is allocated for the multithreaded quiz module in ClassPulse architecture."
        ));

        questions.add(new QuizQuestion(
                4,
                "Which Java standard library class is used by a server to listen for and accept incoming TCP client connections?",
                List.of("A) java.net.Socket", "B) java.net.ServerSocket", "C) java.net.DatagramSocket", "D) java.net.InetAddress"),
                1, // B
                "ServerSocket listens on a TCP port and returns a Socket when a client connects via accept()."
        ));

        questions.add(new QuizQuestion(
                5,
                "Which Java concurrency class provides thread-safe integer operations like increment and get without locks?",
                List.of("A) java.util.concurrent.atomic.AtomicInteger", "B) java.lang.Integer", "C) java.util.concurrent.Semaphore", "D) java.util.Vector"),
                0, // A
                "AtomicInteger uses atomic hardware instructions (CAS) to safely update integers across threads."
        ));

        return Collections.unmodifiableList(questions);
    }
}
