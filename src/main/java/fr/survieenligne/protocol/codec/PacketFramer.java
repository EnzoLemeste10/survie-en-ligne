package fr.survieenligne.protocol.codec;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Encapsule et désencapsule les paquets Minecraft (préfixe VarInt de longueur +
 * support optionnel de la compression Zlib au-dessus d'un seuil configurable).
 */
public final class PacketFramer {

    private static final int MAX_PACKET_SIZE = 2 * 1024 * 1024; // 2 Mio

    public record RawPacket(int packetId, byte[] payload) {}

    private PacketFramer() {}

    public static RawPacket readPacket(InputStream in, int compressionThreshold) throws IOException {
        int packetLength = PacketBuffer.readVarInt(in);
        if (packetLength <= 0 || packetLength > MAX_PACKET_SIZE) {
            throw new IOException("Taille de paquet invalide : " + packetLength);
        }

        byte[] frameBytes = readFully(in, packetLength);
        PacketBuffer frameBuf = new PacketBuffer(frameBytes);

        PacketBuffer packetData;
        if (compressionThreshold >= 0) {
            int uncompressedLen = frameBuf.readVarInt();
            if (uncompressedLen == 0) {
                packetData = frameBuf;
            } else {
                if (uncompressedLen < compressionThreshold || uncompressedLen > MAX_PACKET_SIZE) {
                    throw new IOException("Taille décompressée invalide : " + uncompressedLen);
                }
                byte[] compressed = frameBuf.readBytes(frameBuf.readableBytes());
                byte[] inflated = decompressZlib(compressed, uncompressedLen);
                packetData = new PacketBuffer(inflated);
            }
        } else {
            packetData = frameBuf;
        }

        int packetId = packetData.readVarInt();
        byte[] payload = packetData.readBytes(packetData.readableBytes());
        return new RawPacket(packetId, payload);
    }

    public static void writePacket(OutputStream out, int packetId, byte[] payload, int compressionThreshold) throws IOException {
        ByteArrayOutputStream inner = new ByteArrayOutputStream(payload.length + 5);
        DataOutputStream innerData = new DataOutputStream(inner);
        PacketBuffer.writeVarInt(innerData, packetId);
        innerData.write(payload);
        byte[] uncompressed = inner.toByteArray();

        ByteArrayOutputStream frame = new ByteArrayOutputStream(uncompressed.length + 10);
        DataOutputStream frameData = new DataOutputStream(frame);

        if (compressionThreshold >= 0) {
            if (uncompressed.length >= compressionThreshold) {
                byte[] compressed = compressZlib(uncompressed);
                int totalLen = PacketBuffer.varIntSize(uncompressed.length) + compressed.length;
                PacketBuffer.writeVarInt(frameData, totalLen);
                PacketBuffer.writeVarInt(frameData, uncompressed.length);
                frameData.write(compressed);
            } else {
                int totalLen = 1 + uncompressed.length;
                PacketBuffer.writeVarInt(frameData, totalLen);
                PacketBuffer.writeVarInt(frameData, 0);
                frameData.write(uncompressed);
            }
        } else {
            PacketBuffer.writeVarInt(frameData, uncompressed.length);
            frameData.write(uncompressed);
        }

        out.write(frame.toByteArray());
        out.flush();
    }

    private static byte[] readFully(InputStream in, int length) throws IOException {
        byte[] buffer = new byte[length];
        int offset = 0;
        while (offset < length) {
            int read = in.read(buffer, offset, length - offset);
            if (read == -1) {
                throw new EOFException("Fin de flux avant lecture complète du paquet");
            }
            offset += read;
        }
        return buffer;
    }

    public static byte[] compressZlib(byte[] input) {
        Deflater deflater = new Deflater();
        try {
            deflater.setInput(input);
            deflater.finish();
            ByteArrayOutputStream bos = new ByteArrayOutputStream(input.length);
            byte[] buf = new byte[1024];
            while (!deflater.finished()) {
                int count = deflater.deflate(buf);
                bos.write(buf, 0, count);
            }
            return bos.toByteArray();
        } finally {
            deflater.end();
        }
    }

    public static byte[] decompressZlib(byte[] compressed, int expectedSize) throws IOException {
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(compressed);
            byte[] output = new byte[expectedSize];
            int total = 0;
            while (total < expectedSize && !inflater.finished()) {
                int count = inflater.inflate(output, total, expectedSize - total);
                if (count == 0 && inflater.needsInput()) {
                    break;
                }
                total += count;
            }
            if (total != expectedSize) {
                throw new IOException("Décompression Zlib incomplète : " + total + " / " + expectedSize);
            }
            return output;
        } catch (DataFormatException e) {
            throw new IOException("Flux Zlib corrompu", e);
        } finally {
            inflater.end();
        }
    }
}
