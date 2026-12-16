package com.gitu.expense_tracker.service;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class ReceiptImageTest {
    // A tiny, single-frame WebP fixture.
    static final byte[] WEBP = Base64.getDecoder().decode(
            "UklGRiIAAABXRUJQVlA4IBYAAAAwAQCdASoBAAEADsD+JaQAA3AAAAAA");

    @Test
    void pngJpegAndWebpProduceFreshJpegPixels() throws Exception {
        byte[] png = raster("png", 8, 6, BufferedImage.TYPE_INT_ARGB);
        byte[] jpeg = raster("jpeg", 8, 6, BufferedImage.TYPE_INT_RGB);

        BufferedImage normalizedPng = decode(ReceiptImage.normalize(upload("image/png", png)));
        assertEquals(8, normalizedPng.getWidth());
        assertEquals(6, normalizedPng.getHeight());
        assertEquals(Color.WHITE.getRGB(), normalizedPng.getRGB(0, 0));
        assertEquals(8, decode(ReceiptImage.normalize(upload("image/jpeg", jpeg))).getWidth());
        assertEquals(1, decode(ReceiptImage.normalize(upload("image/webp", WEBP))).getWidth());
    }

    @Test
    void acceptsExtendedStillWebp() throws Exception {
        byte[] extended = ByteBuffer.allocate(WEBP.length + 18)
                .putInt(0x52494646).putInt(Integer.reverseBytes(WEBP.length + 10)).putInt(0x57454250)
                .putInt(0x56503858).putInt(Integer.reverseBytes(10)).put(new byte[10])
                .put(WEBP, 12, WEBP.length - 12).array();
        assertEquals(1, decode(ReceiptImage.normalize(upload("image/webp", extended))).getWidth());
    }

    @Test
    void ignoresFilenameAndDropsOriginalMetadata() throws Exception {
        byte[] jpeg = raster("jpeg", 8, 6, BufferedImage.TYPE_INT_RGB);
        byte[] marker = "fixture-comment".getBytes(StandardCharsets.US_ASCII);
        var withComment = new ByteArrayOutputStream();
        withComment.write(jpeg, 0, 2);
        withComment.write(new byte[]{(byte) 0xff, (byte) 0xfe, 0, (byte) (marker.length + 2)});
        withComment.write(marker);
        withComment.write(jpeg, 2, jpeg.length - 2);
        var file = new MockMultipartFile("image", "ignored-name.ext", "image/jpeg", withComment.toByteArray());
        byte[] normalized = ReceiptImage.normalize(file);
        assertEquals(8, decode(normalized).getWidth());
        assertFalse(new String(normalized, StandardCharsets.ISO_8859_1).contains("fixture-comment"));
    }

    @Test
    void invalidUploadsNeverReachGroq() throws Exception {
        GroqClient groq = mock(GroqClient.class);
        var service = new ScreenshotService(groq, "fixture-model");
        byte[] png = raster("png", 8, 6, BufferedImage.TYPE_INT_RGB);
        byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes(StandardCharsets.US_ASCII);
        assertThrows(IllegalArgumentException.class, () -> service.extractExpenseFromImage(upload("image/svg+xml", svg)));
        assertThrows(IllegalArgumentException.class, () -> service.extractExpenseFromImage(upload("image/png", svg)));
        assertThrows(IllegalArgumentException.class, () -> service.extractExpenseFromImage(upload("image/jpeg", png)));
        assertThrows(IllegalArgumentException.class,
                () -> service.extractExpenseFromImage(upload("image/png", Arrays.copyOf(png, png.length - 4))));
        assertThrows(IllegalArgumentException.class, () -> service.extractExpenseFromImage(upload("image/png", new byte[0])));
        verifyNoInteractions(groq);
    }

    @Test
    void sizeGuardChecksBothReportedLengthAndStream() {
        byte[] tooLarge = new byte[5 * 1024 * 1024 + 1];
        assertThrows(MaxUploadSizeExceededException.class, () -> ReceiptImage.normalize(upload("image/png", tooLarge)));
        var shortReportedLength = new MockMultipartFile("image", "receipt.png", "image/png", new byte[]{1}) {
            @Override
            public InputStream getInputStream() {
                return new ByteArrayInputStream(tooLarge);
            }
        };
        assertThrows(MaxUploadSizeExceededException.class, () -> ReceiptImage.normalize(shortReportedLength));
    }

    @Test
    void rejectsExcessiveSideOrPixelCount() throws Exception {
        var wide = upload("image/png", raster("png", 8193, 1, BufferedImage.TYPE_BYTE_BINARY));
        var large = upload("image/png", raster("png", 6001, 4000, BufferedImage.TYPE_BYTE_BINARY));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> ReceiptImage.normalize(wide))
                .getMessage().contains("24 megapixels"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> ReceiptImage.normalize(large))
                .getMessage().contains("24 megapixels"));
    }

    @Test
    void reducesLargeValidRastersBeforeSendingToTheProvider() throws Exception {
        var image = upload("image/png", raster("png", 3501, 2000, BufferedImage.TYPE_BYTE_BINARY));
        var jpeg = decode(ReceiptImage.normalize(image));
        assertEquals(1751, jpeg.getWidth());
        assertEquals(1000, jpeg.getHeight());
    }

    private static MockMultipartFile upload(String mime, byte[] payload) {
        return new MockMultipartFile("image", "receipt", mime, payload);
    }

    private static BufferedImage decode(byte[] jpeg) throws IOException {
        assertEquals(0xff, Byte.toUnsignedInt(jpeg[0]));
        assertEquals(0xd8, Byte.toUnsignedInt(jpeg[1]));
        return ImageIO.read(new ByteArrayInputStream(jpeg));
    }

    private static byte[] raster(String format, int width, int height, int type) throws IOException {
        var output = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(new BufferedImage(width, height, type), format, output));
        return output.toByteArray();
    }
}
