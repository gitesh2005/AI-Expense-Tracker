package com.gitu.expense_tracker.service;

import com.gitu.expense_tracker.exception.RateLimitExceededException;
import com.gitu.expense_tracker.exception.InvalidInputException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Locale;
import java.util.concurrent.Semaphore;

final class ReceiptImage {
    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final int MAX_SIDE = 8192;
    private static final int MAX_PIXELS = 24_000_000;
    private static final int MAX_OUTPUT_PIXELS = 6_000_000;
    private static final Semaphore DECODER = new Semaphore(1);
    private static final String INVALID = "Receipt image is malformed or does not match its declared format";

    private ReceiptImage() {}

    static byte[] normalize(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new InvalidInputException("Image is required and must not be empty");
        }
        requireSize(file.getSize());
        Format format = Format.fromMime(file.getContentType());
        if (!DECODER.tryAcquire()) {
            throw new RateLimitExceededException(2);
        }
        try {
            byte[] bytes;
            try (var input = file.getInputStream()) {
                bytes = input.readNBytes(MAX_BYTES + 1);
            }
            requireSize(bytes.length);
            format.checkContainer(ByteBuffer.wrap(bytes));
            byte[] jpeg = encodeJpeg(decode(bytes, format));
            requireSize(jpeg.length);
            return jpeg;
        } catch (InvalidImage | MaxUploadSizeExceededException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new InvalidImage(INVALID);
        } finally {
            DECODER.release();
        }
    }

    private static void requireSize(long length) {
        if (length > MAX_BYTES) {
            throw new MaxUploadSizeExceededException(MAX_BYTES);
        }
    }

    private static BufferedImage decode(byte[] bytes, Format format) throws IOException {
        var reader = ImageIO.getImageReadersByFormatName(format.name()).next();
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            reader.setInput(input, true, true);
            reader.addIIOReadWarningListener((source, warning) -> {
                throw new InvalidImage(INVALID);
            });
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            requireDimensions(width, height);
            int step = (long) width * height <= MAX_OUTPUT_PIXELS ? 1 : 2;
            var params = reader.getDefaultReadParam();
            params.setSourceSubsampling(step, step, 0, 0);
            return reader.read(0, params);
        } finally {
            reader.dispose();
        }
    }

    private static void requireDimensions(int width, int height) {
        if (width < 1 || height < 1 || width > MAX_SIDE || height > MAX_SIDE || (long) width * height > MAX_PIXELS) {
            throw new InvalidImage("Receipt image exceeds 8,192 pixels per side or 24 megapixels");
        }
    }

    private static byte[] encodeJpeg(BufferedImage decoded) throws IOException {
        var rgb = new BufferedImage(decoded.getWidth(), decoded.getHeight(), BufferedImage.TYPE_INT_RGB);
        var graphics = rgb.createGraphics();
        try {
            graphics.drawImage(decoded, 0, 0, Color.WHITE, null);
        } finally {
            graphics.dispose();
        }
        var bytes = new ByteArrayOutputStream();
        var writer = ImageIO.getImageWritersByFormatName("JPEG").next();
        try (var output = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(output);
            var params = writer.getDefaultWriteParam();
            params.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            params.setCompressionQuality(0.9f);
            writer.write(null, new IIOImage(rgb, null, null), params);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    private static final class InvalidImage extends InvalidInputException {
        InvalidImage(String message) {
            super(message);
        }
    }

    private enum Format {
        PNG, JPEG, WEBP;

        static Format fromMime(String type) {
            if (type != null) {
                switch (type.split(";", 2)[0].strip().toLowerCase(Locale.ROOT)) {
                    case "image/png": return PNG;
                    case "image/jpeg": return JPEG;
                    case "image/webp": return WEBP;
                }
            }
            throw new InvalidInputException("Only PNG, JPEG, and WebP images are supported");
        }

        void checkContainer(ByteBuffer bytes) {
            switch (this) {
                case PNG -> {
                    if (bytes.getLong() != 0x89504e470d0a1a0aL) {
                        throw new InvalidImage(INVALID);
                    }
                    checkPngChunks(bytes);
                }
                case JPEG -> {
                    if (bytes.getShort() != (short) 0xffd8
                            || bytes.getShort(bytes.limit() - 2) != (short) 0xffd9) {
                        throw new InvalidImage(INVALID);
                    }
                }
                case WEBP -> checkWebp(bytes);
            }
        }

        private static void checkPngChunks(ByteBuffer bytes) {
            while (bytes.remaining() >= 12) {
                long length = Integer.toUnsignedLong(bytes.getInt());
                int type = bytes.getInt();
                if (length > bytes.remaining() - 4L || type == 0x6163544c) { // acTL
                    break;
                }
                bytes.position(bytes.position() + (int) length + 4); // Skip data and CRC.
                if (type == 0x49454e44 && length == 0 && !bytes.hasRemaining()) { // IEND
                    return;
                }
            }
            throw new InvalidImage(INVALID);
        }

        private static void checkWebp(ByteBuffer bytes) {
            if (bytes.getInt() != 0x52494646 || bytes.getInt(8) != 0x57454250
                    || bytes.order(ByteOrder.LITTLE_ENDIAN).getInt(4) != bytes.limit() - 8) { // RIFF, WEBP
                throw new InvalidImage(INVALID);
            }
            bytes.order(ByteOrder.BIG_ENDIAN).position(12);
            int canvasWidth = 0;
            int canvasHeight = 0;
            boolean hasFrame = false;
            while (bytes.remaining() >= 8) {
                int type = bytes.getInt();
                long length = Integer.toUnsignedLong(Integer.reverseBytes(bytes.getInt()));
                long padded = length + (length & 1);
                int data = bytes.position();
                if (padded > bytes.remaining() || type == 0x414e494d || type == 0x414e4d46) { // ANIM, ANMF
                    throw new InvalidImage(INVALID);
                }
                if (type == 0x56503858) { // VP8X
                    if (data != 20 || length != 10 || (bytes.get(data) & 2) != 0) {
                        throw new InvalidImage(INVALID);
                    }
                    canvasWidth = webpCanvasSide(bytes, data + 4);
                    canvasHeight = webpCanvasSide(bytes, data + 7);
                    requireDimensions(canvasWidth, canvasHeight);
                } else if (type == 0x56503820 || type == 0x5650384c) { // VP8, VP8L
                    if (hasFrame || (data != 20 && canvasWidth == 0)) {
                        throw new InvalidImage(INVALID);
                    }
                    checkWebpFrame(bytes, length, type == 0x5650384c, canvasWidth, canvasHeight);
                    hasFrame = true;
                }
                bytes.position(data + (int) padded);
            }
            if (bytes.hasRemaining() || !hasFrame) {
                throw new InvalidImage(INVALID);
            }
        }

        private static int webpCanvasSide(ByteBuffer bytes, int offset) {
            return 1 + (Short.toUnsignedInt(Short.reverseBytes(bytes.getShort(offset)))
                    | (Byte.toUnsignedInt(bytes.get(offset + 2)) << 16));
        }

        private static void checkWebpFrame(ByteBuffer bytes, long length, boolean lossless,
                                           int canvasWidth, int canvasHeight) {
            int offset = bytes.position();
            int width;
            int height;
            if (lossless) {
                if (length < 5 || bytes.get(offset) != 0x2f) {
                    throw new InvalidImage(INVALID);
                }
                int dimensions = Integer.reverseBytes(bytes.getInt(offset + 1));
                width = 1 + (dimensions & 0x3fff);
                height = 1 + ((dimensions >>> 14) & 0x3fff);
            } else {
                if (length < 10 || (bytes.get(offset) & 1) != 0 || bytes.get(offset + 3) != (byte) 0x9d
                        || bytes.getShort(offset + 4) != 0x012a) {
                    throw new InvalidImage(INVALID);
                }
                width = Short.reverseBytes(bytes.getShort(offset + 6)) & 0x3fff;
                height = Short.reverseBytes(bytes.getShort(offset + 8)) & 0x3fff;
            }
            requireDimensions(width, height);
            if (canvasWidth != 0 && (width != canvasWidth || height != canvasHeight)) {
                throw new InvalidImage(INVALID);
            }
        }
    }
}
