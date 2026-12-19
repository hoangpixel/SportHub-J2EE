package com.sporthub.service;

import java.io.*;
import java.nio.*;
import java.util.Set;
import javax.imageio.ImageIO;
import org.springframework.web.multipart.MultipartFile;

final class TeamLogoImage {
    static void validate(MultipartFile file) {
        if (file == null
                || file.isEmpty()
                || file.getSize() > 5 * 1024 * 1024
                || !Set.of("image/png", "image/jpeg", "image/webp")
                        .contains(file.getContentType() == null ? "" : file.getContentType()))
            throw new IllegalArgumentException("Logo phải là JPG, PNG hoặc WEBP, tối đa 5MB.");
        String filename =
                file.getOriginalFilename() == null
                        ? ""
                        : file.getOriginalFilename().toLowerCase(java.util.Locale.ROOT);
        if (!(file.getContentType().equals("image/png") && filename.endsWith(".png")
                || file.getContentType().equals("image/jpeg")
                        && (filename.endsWith(".jpg") || filename.endsWith(".jpeg"))
                || file.getContentType().equals("image/webp") && filename.endsWith(".webp")))
            throw new IllegalArgumentException(
                    "Tên và nội dung ảnh phải cùng định dạng JPG, PNG hoặc WEBP.");
        try {
            byte[] bytes = file.getBytes();
            String type = file.getContentType();
            if (type.equals("image/webp")) {
                boolean valid =
                        bytes.length >= 30
                                && new String(
                                                bytes,
                                                0,
                                                4,
                                                java.nio.charset.StandardCharsets.US_ASCII)
                                        .equals("RIFF")
                                && new String(
                                                bytes,
                                                8,
                                                4,
                                                java.nio.charset.StandardCharsets.US_ASCII)
                                        .equals("WEBP")
                                && Integer.toUnsignedLong(
                                                ByteBuffer.wrap(bytes, 4, 4)
                                                        .order(ByteOrder.LITTLE_ENDIAN)
                                                        .getInt())
                                        == bytes.length - 8;
                int offset = 12;
                boolean image = false;
                while (valid && offset + 8 <= bytes.length) {
                    String chunk =
                            new String(
                                    bytes, offset, 4, java.nio.charset.StandardCharsets.US_ASCII);
                    long length =
                            Integer.toUnsignedLong(
                                    ByteBuffer.wrap(bytes, offset + 4, 4)
                                            .order(ByteOrder.LITTLE_ENDIAN)
                                            .getInt());
                    if (length > bytes.length - offset - 8) {
                        valid = false;
                        break;
                    }
                    image |= Set.of("VP8 ", "VP8L").contains(chunk) && length > 5;
                    offset += 8 + (int) length + ((int) length % 2);
                }
                if (!valid || !image || offset != bytes.length)
                    throw new IllegalArgumentException("Nội dung WEBP không hợp lệ.");
            } else {
                boolean signature =
                        type.equals("image/png")
                                ? bytes.length > 8
                                        && ByteBuffer.wrap(bytes).getLong() == 0x89504e470d0a1a0aL
                                : bytes.length > 3
                                        && (bytes[0] & 255) == 255
                                        && (bytes[1] & 255) == 216
                                        && (bytes[2] & 255) == 255;
                try (var input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
                    var readers = ImageIO.getImageReaders(input);
                    if (!signature || !readers.hasNext())
                        throw new IllegalArgumentException("Nội dung ảnh không hợp lệ.");
                    var reader = readers.next();
                    try {
                        reader.setInput(input);
                        if ((long) reader.getWidth(0) * reader.getHeight(0) > 25_000_000
                                || reader.read(0) == null)
                            throw new IllegalArgumentException("Ảnh quá lớn hoặc không hợp lệ.");
                    } finally {
                        reader.dispose();
                    }
                }
            }
        } catch (IOException bad) {
            throw new IllegalArgumentException("Không đọc được nội dung ảnh.");
        }
    }
}
