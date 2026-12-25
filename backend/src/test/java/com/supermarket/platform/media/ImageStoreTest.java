package com.supermarket.platform.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.supermarket.platform.common.error.ApiException;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class ImageStoreTest {

    private final Map<String, byte[]> files = new HashMap<>();
    private final ImageStore store = new ImageStore(new ObjectStorage() {
        @Override
        public void put(String key, byte[] content, String contentType) {
            files.put(key, content);
        }

        @Override
        public byte[] get(String key) {
            return files.get(key);
        }

        @Override
        public void delete(String key) {
            files.remove(key);
        }
    }, new MediaProperties(MediaProperties.Kind.LOCAL, "https://cdn.example/", Path.of("."), null));

    @Test
    void writesALargeAndASmallJpegOnWhite() throws Exception {
        var transparent = new BufferedImage(1500, 750, BufferedImage.TYPE_INT_ARGB);
        String key = store.save("products", encode(transparent, "png"), 1000);
        BufferedImage large = ImageIO.read(new ByteArrayInputStream(files.get(key + "/large.jpg")));
        BufferedImage small = ImageIO.read(new ByteArrayInputStream(files.get(key + "/small.jpg")));
        assertThat(large.getWidth()).isEqualTo(1000);
        assertThat(small.getWidth()).isEqualTo(ImageStore.THUMBNAIL_EDGE);
        assertThat(new Color(large.getRGB(500, 250))).isEqualTo(Color.WHITE);
        assertThat(store.urls(key).url()).isEqualTo("https://cdn.example/" + key + "/large.jpg");
        store.delete(key);
        assertThat(files).isEmpty();
    }

    @Test
    void neverEnlargesASmallPicture() throws Exception {
        String key = store.save("products", encode(new BufferedImage(50, 40, BufferedImage.TYPE_INT_RGB), "png"), 1000);
        assertThat(ImageIO.read(new ByteArrayInputStream(files.get(key + "/large.jpg"))).getWidth()).isEqualTo(50);
    }

    /** Red on the left, blue on the right, 40 by 20. Each case says which corner red must reach once turned upright. */
    @Test
    void turnsPhonePhotosUpright() {
        var photo = new BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 40; x++) {
            for (int y = 0; y < 20; y++) {
                photo.setRGB(x, y, (x < 20 ? Color.RED : Color.BLUE).getRGB());
            }
        }
        assertThat(ImageStore.turnUpright(photo, 1)).isSameAs(photo);
        BufferedImage upsideDown = ImageStore.turnUpright(photo, 3);
        assertThat(new Color(upsideDown.getRGB(35, 10))).isEqualTo(Color.RED);
        BufferedImage clockwise = ImageStore.turnUpright(photo, 6);
        assertThat(clockwise.getWidth()).isEqualTo(20);
        assertThat(clockwise.getHeight()).isEqualTo(40);
        assertThat(new Color(clockwise.getRGB(10, 5))).isEqualTo(Color.RED);
        BufferedImage counterClockwise = ImageStore.turnUpright(photo, 8);
        assertThat(new Color(counterClockwise.getRGB(10, 35))).isEqualTo(Color.RED);
    }

    @Test
    void refusesPicturesThatWouldFillTheMemory() throws Exception {
        byte[] png = encode(new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB), "png");
        // Claims to be 60,000 by 60,000 in its header.
        for (int offset : new int[] {16, 20}) {
            png[offset] = 0;
            png[offset + 1] = 0;
            png[offset + 2] = (byte) 0xEA;
            png[offset + 3] = 0x60;
        }
        assertThatThrownBy(() -> store.save("products", png, 1000)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> store.save("products", new byte[0], 1000)).isInstanceOf(ApiException.class);
    }

    private static byte[] encode(BufferedImage image, String format) throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(image, format, bytes);
        return bytes.toByteArray();
    }
}
