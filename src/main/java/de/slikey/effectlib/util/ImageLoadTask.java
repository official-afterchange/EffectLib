package de.slikey.effectlib.util;

import java.net.URL;
import java.io.File;
import java.io.InputStream;
import java.net.URLEncoder;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import javax.imageio.ImageIO;
import java.util.logging.Level;
import javax.imageio.ImageReader;
import java.net.HttpURLConnection;
import java.awt.image.BufferedImage;
import javax.imageio.stream.ImageInputStream;

import de.slikey.effectlib.EffectManager;

public class ImageLoadTask implements Runnable {

    private static final int REQUEST_TIMEOUT = 30000;
    private static boolean dirsMade = false;
    private final String fileName;
    private final ImageLoadCallback callback;
    private final EffectManager effectManager;

    public ImageLoadTask(EffectManager manager, String fileName, ImageLoadCallback callback) {
        this.fileName = fileName;
        this.callback = callback;
        this.effectManager = manager;
    }

    /**
     * Downloads the image to a temporary file, then moves it into the cache: a failed download used to leave a
     * partial file there, which was then read instead of the image on every later load.
     */
    private void download(File imageFile) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(fileName).openConnection();
        conn.setConnectTimeout(REQUEST_TIMEOUT);
        conn.setReadTimeout(REQUEST_TIMEOUT);
        conn.setInstanceFollowRedirects(true);

        Path temporary = Files.createTempFile(imageFile.getParentFile().toPath(), "download", ".tmp");
        try {
            try (InputStream in = conn.getInputStream()) {
                Files.copy(in, temporary, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.move(temporary, imageFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
            conn.disconnect();
        }
    }

    @Override
    public void run() {
        BufferedImage[] images;
        File imageFile;
        if (fileName.startsWith("http")) {
            try {
                File cacheFolder = effectManager.getImageCacheFolder();
                if (cacheFolder == null) {
                    // This should never really happen anymore, but leaving the check here just in case.
                    effectManager.getLogger().log(Level.WARNING, "Can't load from URL because no cache folder has been set by the owning plugin: " + fileName);
                    callback.loaded(new BufferedImage[0]);
                    return;
                }

                if (!dirsMade) {
                    dirsMade = true;
                    if (!cacheFolder.exists() && !cacheFolder.mkdirs()) {
                        effectManager.onError("Could not create cache folder: " + cacheFolder.getAbsolutePath());
                    }
                }

                String cacheFileName = URLEncoder.encode(fileName, "UTF-8");
                imageFile = new File(cacheFolder, cacheFileName);
                if (!imageFile.exists()) download(imageFile);
            } catch (Exception ex) {
                effectManager.getLogger().log(Level.WARNING, "Failed to load file " + fileName, ex);
                callback.loaded(new BufferedImage[0]);
                return;
            }
        } else if (!fileName.startsWith(File.pathSeparator)) {
            imageFile = new File(effectManager.getOwningPlugin().getDataFolder(), fileName);
            if (!imageFile.exists()) imageFile = new File(fileName);
        } else {
            imageFile = new File(fileName);
        }
        if (!imageFile.exists()) {
            effectManager.getLogger().log(Level.WARNING, "Failed to find file " + fileName);
            images = new BufferedImage[0];
            callback.loaded(images);
            return;
        }
        try {
            if (fileName.endsWith(".gif")) {
                ImageReader reader = ImageIO.getImageReadersBySuffix("GIF").next();
                try (ImageInputStream in = ImageIO.createImageInputStream(imageFile)) {
                    reader.setInput(in);
                    int numImages = reader.getNumImages(true);
                    images = new BufferedImage[numImages];
                    for (int i = 0; i < numImages; i++) {
                        images[i] = reader.read(i);
                    }
                } finally {
                    reader.dispose();
                }
            } else {
                BufferedImage image = ImageIO.read(imageFile);
                if (image == null) {
                    // ImageIO returns null for a format it cannot read: effects expect images, not nulls.
                    effectManager.getLogger().log(Level.WARNING, "Unsupported image format: " + fileName);
                    images = new BufferedImage[0];
                } else {
                    images = new BufferedImage[] {image};
                }
            }
        } catch (Exception ex) {
            effectManager.getLogger().log(Level.WARNING, "Failed to load file " + fileName, ex);
            images = new BufferedImage[0];
        }

        // Do not keep an unreadable download: the image could be fixed at the URL later.
        if (images.length == 0 && fileName.startsWith("http") && !imageFile.delete())
            effectManager.getLogger().log(Level.WARNING, "Could not delete unreadable cached image " + imageFile);

        callback.loaded(images);
    }

}
