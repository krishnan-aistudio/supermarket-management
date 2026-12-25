package com.supermarket.platform.media;

import com.supermarket.platform.common.error.ApiException;
import com.drew.imaging.ImageMetadataReader;
import com.drew.imaging.ImageProcessingException;
import com.drew.metadata.exif.ExifIFD0Directory;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.UUID;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Stores pictures. Every upload is decoded and written again as a large and a small JPEG, which drops hidden data such as
 * the photographer's location and anything that is not really a picture.
 */
@Component
public class ImageStore {

    /** Links to both sizes. */
    public record ImageUrls(String url, String thumbnailUrl) {
    }

    static final int THUMBNAIL_EDGE = 360;
    /** Checked before decoding, because a tiny file can claim to be an enormous picture. */
    private static final long MAX_PIXELS = 40_000_000;
    private static final String LARGE = "/large.jpg";
    private static final String SMALL = "/small.jpg";

    private final ObjectStorage storage;
    private final String baseUrl;

    ImageStore(ObjectStorage storage, MediaProperties properties) {
        this.storage = storage;
        this.baseUrl = properties.publicBaseUrl().replaceAll("/+$", "");
    }

    /**
     * @param folder  what the picture belongs to, such as "products"
     * @param maxEdge the longest side of the large copy, in pixels
     * @return the key to keep in the database
     */
    public String save(String folder, byte[] upload, int maxEdge) {
        BufferedImage picture = turnUpright(decode(upload), orientation(upload));
        String key = folder + "/" + UUID.randomUUID();
        // If the caller's transaction fails, no row points at the files, so remove them.
        onCompletion(TransactionSynchronization.STATUS_ROLLED_BACK, () -> remove(key));
        storage.put(key + LARGE, jpeg(fit(picture, maxEdge)), "image/jpeg");
        storage.put(key + SMALL, jpeg(fit(picture, THUMBNAIL_EDGE)), "image/jpeg");
        return key;
    }

    /** For pictures that only some people may see, such as a driving licence. There is no link to them: use {@link #read}. */
    public String savePrivate(String folder, byte[] upload, int maxEdge) {
        return save(ObjectStorage.PRIVATE + folder, upload, maxEdge);
    }

    /** The large copy, as a JPEG. */
    public byte[] read(String key) {
        return storage.get(key + LARGE);
    }

    /** Removes the files once the caller's transaction has committed, so a rollback never leaves a broken picture. */
    public void delete(String key) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            onCompletion(TransactionSynchronization.STATUS_COMMITTED, () -> remove(key));
        } else {
            remove(key);
        }
    }

    public @Nullable ImageUrls urls(@Nullable String key) {
        return key == null ? null : new ImageUrls(baseUrl + "/" + key + LARGE, baseUrl + "/" + key + SMALL);
    }

    private void remove(String key) {
        storage.delete(key + LARGE);
        storage.delete(key + SMALL);
    }

    private static void onCompletion(int wanted, Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == wanted) {
                        action.run();
                    }
                }
            });
        }
    }

    private static BufferedImage decode(byte[] upload) {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(upload))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (readers.hasNext()) {
                ImageReader reader = readers.next();
                try {
                    String format = reader.getFormatName().toLowerCase();
                    if (format.equals("jpeg") || format.equals("png")) {
                        reader.setInput(input, true, true);
                        if ((long) reader.getWidth(0) * reader.getHeight(0) > MAX_PIXELS) {
                            throw ApiException.badRequest("IMAGE_TOO_LARGE", "Use a picture of at most 40 megapixels.");
                        }
                        return reader.read(0);
                    }
                } finally {
                    reader.dispose();
                }
            }
        } catch (IOException | RuntimeException e) {
            if (e instanceof ApiException known) {
                throw known;
            }
            // Damaged file: reported below, like any other that is not a picture.
        }
        throw ApiException.badRequest("INVALID_IMAGE", "Upload a JPEG or PNG picture.");
    }

    /** Phones store portraits sideways, with a note saying how to turn them. That note is lost on saving, so act on it now. */
    private static int orientation(byte[] upload) {
        try {
            var exif = ImageMetadataReader.readMetadata(new ByteArrayInputStream(upload))
                    .getFirstDirectoryOfType(ExifIFD0Directory.class);
            Integer value = exif == null ? null : exif.getInteger(ExifIFD0Directory.TAG_ORIENTATION);
            return value == null ? 1 : value;
        } catch (IOException | ImageProcessingException e) {
            return 1;
        }
    }

    static BufferedImage turnUpright(BufferedImage source, int orientation) {
        if (orientation < 2 || orientation > 8) {
            return source;
        }
        int w = source.getWidth();
        int h = source.getHeight();
        AffineTransform move = switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
            default -> new AffineTransform(0, -1, 1, 0, 0, w);
        };
        boolean sideways = orientation >= 5;
        var target = new BufferedImage(sideways ? h : w, sideways ? w : h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = target.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, target.getWidth(), target.getHeight());
        g.drawImage(source, move, null);
        g.dispose();
        return target;
    }

    /** Halves repeatedly before the last step, which keeps small text on packaging readable. Transparency becomes white. */
    private static BufferedImage fit(BufferedImage source, int maxEdge) {
        double scale = Math.min(1, (double) maxEdge / Math.max(source.getWidth(), source.getHeight()));
        int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(source.getHeight() * scale));
        BufferedImage current = source;
        while (current.getWidth() / 2 >= width && current.getHeight() / 2 >= height && current.getWidth() > width) {
            current = draw(current, Math.max(width, current.getWidth() / 2), Math.max(height, current.getHeight() / 2));
        }
        return draw(current, width, height);
    }

    private static BufferedImage draw(BufferedImage source, int width, int height) {
        var target = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = target.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(source, 0, 0, width, height, Color.WHITE, null);
        g.dispose();
        return target;
    }

    private static byte[] jpeg(BufferedImage picture) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try {
            var bytes = new ByteArrayOutputStream();
            ImageWriteParam settings = writer.getDefaultWriteParam();
            settings.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            settings.setCompressionQuality(0.86f);
            try (var output = ImageIO.createImageOutputStream(bytes)) {
                writer.setOutput(output);
                writer.write(null, new IIOImage(picture, null, null), settings);
            }
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } finally {
            writer.dispose();
        }
    }
}
