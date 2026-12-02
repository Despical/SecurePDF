/*
 * SecurePDF - Safe PDF viewing with content disarm and reconstruction.
 * Copyright (C) 2026  Berke Akçen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package dev.despical.securepdf.scan;

import dev.despical.securepdf.config.AppProperties;
import lombok.extern.slf4j.Slf4j;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Minimal {@code clamd} client speaking the {@code INSTREAM} protocol over TCP,
 * so the file never has to be shared with the ClamAV container's filesystem.
 *
 * @author Despical
 * <p>
 * Created at 02.12.2026
 */
@Slf4j
public class ClamAvScanner implements VirusScanner {

    private static final int CHUNK_SIZE = 64 * 1024;

    private final AppProperties.ClamAv properties;

    public ClamAvScanner(AppProperties.ClamAv properties) {
        this.properties = properties;
    }

    @Override
    public ScanResult scan(Path path) {
        try (Socket socket = connect();
             DataOutputStream output = new DataOutputStream(socket.getOutputStream());
             InputStream file = Files.newInputStream(path)) {
            output.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));

            byte[] buffer = new byte[CHUNK_SIZE];
            int read;

            while ((read = file.read(buffer)) != -1) {
                output.writeInt(read);
                output.write(buffer, 0, read);
            }

            output.writeInt(0);
            output.flush();

            String reply = readReply(socket.getInputStream());

            if (reply.endsWith("OK")) {
                return ScanResult.ok();
            }

            if (reply.endsWith("FOUND")) {
                String signature = reply.substring(reply.indexOf(':') + 1, reply.length() - "FOUND".length()).strip();
                return new ScanResult(false, signature);
            }

            throw new ScannerUnavailableException("Unexpected clamd reply: " + reply, null);
        } catch (IOException exception) {
            throw new ScannerUnavailableException("clamd is not reachable", exception);
        }
    }

    @Override
    public String engine() {
        return "ClamAV";
    }

    @Override
    public boolean ping() {
        try (Socket socket = connect()) {
            socket.getOutputStream().write("zPING\0".getBytes(StandardCharsets.US_ASCII));
            return "PONG".equals(readReply(socket.getInputStream()));
        } catch (IOException exception) {
            return false;
        }
    }

    private Socket connect() throws IOException {
        int timeout = (int) properties.timeout().toMillis();
        Socket socket = new Socket();
        socket.setSoTimeout(timeout);
        socket.connect(new InetSocketAddress(properties.host(), properties.port()), Math.min(timeout, 5000));
        return socket;
    }

    private static String readReply(InputStream input) throws IOException {
        ByteArrayOutputStream reply = new ByteArrayOutputStream();
        int value;

        while ((value = input.read()) != -1 && value != 0) {
            reply.write(value);

            if (reply.size() > 4096) {
                break;
            }
        }

        return reply.toString(StandardCharsets.US_ASCII).strip();
    }
}
