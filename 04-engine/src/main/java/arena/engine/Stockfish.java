package arena.engine;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class Stockfish {
    private static final Duration HANDSHAKE_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration AVAILABILITY_TTL = Duration.ofSeconds(3);
    private final String nativePath;
    private final Path script;
    private volatile Health health;

    private record Health(boolean ready, long expiresAt) {}

    Stockfish(@Value("${arena.engine.native}") String nativePath, @Value("${arena.engine.script}") String script) {
        this.nativePath = nativePath;
        this.script = Path.of(script).toAbsolutePath();
    }

    synchronized boolean available() {
        boolean installed = nativePath.isBlank() ? Files.isRegularFile(script) : Files.isExecutable(Path.of(nativePath));
        if (!installed) {
            health = null;
            return false;
        }
        Health current = health;
        if (current != null && System.nanoTime() < current.expiresAt()) return current.ready();

        boolean ready;
        try (var worker = open(20)) {
            ready = true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } catch (IOException failed) {
            ready = false;
        }
        health = new Health(ready, System.nanoTime() + AVAILABILITY_TTL.toNanos());
        return ready;
    }

    void recheckAvailability() {
        health = null;
    }

    Worker open(int skill) throws IOException, InterruptedException {
        var command = nativePath.isBlank() ? List.of("node", script.toString()) : List.of(nativePath);
        var process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        var worker = new Worker(process);
        long deadline = System.nanoTime() + HANDSHAKE_TIMEOUT.toNanos();
        try {
            worker.send("uci");
            worker.waitFor("uciok", deadline);
            worker.send("setoption name Threads value 1");
            worker.send("setoption name Hash value 16");
            worker.send("setoption name Skill Level value " + skill);
            worker.send("isready");
            worker.waitFor("readyok", deadline);
            return worker;
        } catch (IOException | InterruptedException error) {
            worker.close();
            throw error;
        }
    }

    record Search(String uci, Integer centipawns, Integer mate) {}

    static class Worker implements AutoCloseable {
        private static final String CLOSED = "\0";
        private static final Pattern SCORE = Pattern.compile("\\bscore (cp|mate) (-?\\d+)\\b");
        private static final Duration TIMEOUT = Duration.ofSeconds(8);

        private final Process process;
        private final BufferedWriter command;
        private final BlockingQueue<String> output = new ArrayBlockingQueue<>(2048);
        private final Thread reader;

        Worker(Process process) {
            this.process = process;
            command = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
            reader = Thread.ofVirtual().name("stockfish-output").start(this::readOutput);
        }

        private void readOutput() {
            try (var input = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = input.readLine()) != null) output.put(line);
            } catch (IOException ignored) {
                // The waiting caller handles end of output.
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } finally {
                output.offer(CLOSED);
            }
        }

        Search search(String fen, int depth, int moveMillis) throws IOException, InterruptedException {
            send("position fen " + fen);
            send("go depth " + depth + " movetime " + moveMillis);
            Integer centipawns = null;
            Integer mate = null;
            boolean white = fen.split(" ")[1].equals("w");
            int sign = white ? 1 : -1;
            long deadline = System.nanoTime() + TIMEOUT.toNanos();
            while (true) {
                String line = next(deadline);
                if (line.startsWith("bestmove ")) {
                    String uci = line.split(" ")[1];
                    return new Search(uci, centipawns, mate);
                }
                var score = SCORE.matcher(line);
                if (score.find()) {
                    int value = Integer.parseInt(score.group(2));
                    if (score.group(1).equals("cp")) {
                        centipawns = value * sign;
                        mate = null;
                    } else {
                        mate = value * sign;
                        centipawns = null;
                    }
                }
            }
        }

        private void waitFor(String keyword, long deadline) throws IOException, InterruptedException {
            while (!next(deadline).equals(keyword)) {
                // UCI can emit identification and option lines before its acknowledgement.
            }
        }

        private String next(long deadline) throws IOException, InterruptedException {
            long remaining = Math.max(0, deadline - System.nanoTime());
            String line = output.poll(remaining, TimeUnit.NANOSECONDS);
            if (line == null) throw new IOException("Stockfish did not respond in time.");
            if (CLOSED.equals(line)) throw new IOException("Stockfish exited.");
            return line;
        }

        private void send(String message) throws IOException {
            command.write(message);
            command.newLine();
            command.flush();
        }

        @Override
        public void close() {
            try {
                command.close();
            } catch (IOException ignored) {
                // The child may have already exited.
            }
            process.destroyForcibly();
            reader.interrupt();
        }
    }
}
