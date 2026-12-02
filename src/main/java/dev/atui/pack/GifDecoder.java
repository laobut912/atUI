package dev.atui.pack;

import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.logging.Logger;

/**
 * Pure-JDK animated GIF decoder handling frame disposal, sub-rectangles, per-frame delays,
 * scaling, and optional rounded-corner clipping with zero external dependencies.
 */
public final class GifDecoder {

    public record DecodedFrame(BufferedImage image, int delayMs) {}

    private GifDecoder() {}

    public static List<DecodedFrame> decode(
            Path gifPath,
            int targetW,
            int targetH,
            int cornerRadius,
            int maxFrames,
            double speed,
            Logger logger
    ) {
        if (gifPath == null || !Files.isRegularFile(gifPath)) {
            return List.of(new DecodedFrame(buildMissingFrame(targetW, targetH), 250));
        }

        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("gif");
        if (!readers.hasNext()) {
            return List.of(new DecodedFrame(buildMissingFrame(targetW, targetH), 250));
        }

        ImageReader reader = readers.next();
        try (ImageInputStream stream = ImageIO.createImageInputStream(gifPath.toFile())) {
            reader.setInput(stream, false);
            int totalFrames = reader.getNumImages(true);
            if (totalFrames <= 0) {
                return List.of(new DecodedFrame(buildMissingFrame(targetW, targetH), 250));
            }

            // Determine logical canvas dimensions
            int logicalW = 0;
            int logicalH = 0;
            IIOMetadata streamMeta = reader.getStreamMetadata();
            if (streamMeta != null) {
                Node tree = streamMeta.getAsTree(streamMeta.getNativeMetadataFormatName());
                Node lsd = findChild(tree, "LogicalScreenDescriptor");
                if (lsd != null) {
                    logicalW = attrInt(lsd, "logicalScreenWidth", 0);
                    logicalH = attrInt(lsd, "logicalScreenHeight", 0);
                }
            }
            BufferedImage firstRaw = reader.read(0);
            if (logicalW <= 0) logicalW = firstRaw.getWidth();
            if (logicalH <= 0) logicalH = firstRaw.getHeight();

            BufferedImage master = new BufferedImage(logicalW, logicalH, BufferedImage.TYPE_INT_ARGB);
            Graphics2D mg = master.createGraphics();
            mg.setComposite(AlphaComposite.SrcOver);

            int stride = totalFrames > maxFrames ? (int) Math.ceil((double) totalFrames / maxFrames) : 1;
            List<DecodedFrame> result = new ArrayList<>();
            BufferedImage previousSnapshot = null;

            for (int i = 0; i < totalFrames; i++) {
                BufferedImage raw = (i == 0) ? firstRaw : reader.read(i);
                IIOMetadata meta = reader.getImageMetadata(i);
                Node root = meta != null ? meta.getAsTree("javax_imageio_gif_image_1.0") : null;

                int x = 0;
                int y = 0;
                int delayCs = 10; // default 100ms
                String disposal = "none";

                if (root != null) {
                    Node imgDesc = findChild(root, "ImageDescriptor");
                    if (imgDesc != null) {
                        x = attrInt(imgDesc, "imageLeftPosition", 0);
                        y = attrInt(imgDesc, "imageTopPosition", 0);
                    }
                    Node gce = findChild(root, "GraphicControlExtension");
                    if (gce != null) {
                        delayCs = Math.max(2, attrInt(gce, "delayTime", 10));
                        String dm = attrStr(gce, "disposalMethod", "none");
                        if (dm != null) disposal = dm;
                    }
                }

                if ("restoreToPrevious".equals(disposal)) {
                    previousSnapshot = copyImage(master);
                }

                mg.drawImage(raw, x, y, null);

                if (i % stride == 0 && result.size() < maxFrames) {
                    int scaledDelay = Math.max(20, (int) Math.round((delayCs * 10.0 * stride) / Math.max(0.1, speed)));
                    result.add(new DecodedFrame(scaleAndClip(master, targetW, targetH, cornerRadius), scaledDelay));
                }

                if ("restoreToBackgroundColor".equals(disposal)) {
                    mg.setComposite(AlphaComposite.Clear);
                    mg.fillRect(x, y, raw.getWidth(), raw.getHeight());
                    mg.setComposite(AlphaComposite.SrcOver);
                } else if ("restoreToPrevious".equals(disposal) && previousSnapshot != null) {
                    mg.setComposite(AlphaComposite.Src);
                    mg.drawImage(previousSnapshot, 0, 0, null);
                    mg.setComposite(AlphaComposite.SrcOver);
                }
            }
            mg.dispose();
            return result.isEmpty()
                    ? List.of(new DecodedFrame(buildMissingFrame(targetW, targetH), 250))
                    : result;
        } catch (IOException ex) {
            if (logger != null) {
                logger.warning("Failed to decode GIF '" + gifPath.getFileName() + "': " + ex.getMessage());
            }
            return List.of(new DecodedFrame(buildMissingFrame(targetW, targetH), 250));
        } finally {
            reader.dispose();
        }
    }

    private static BufferedImage scaleAndClip(BufferedImage src, int w, int h, int radius) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        if (radius > 0) {
            int r = Math.min(radius, Math.min(w, h) / 2);
            g.setClip(new RoundRectangle2D.Double(0, 0, w, h, r * 2.0, r * 2.0));
        }
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();

        // Right-edge anchor pixel for deterministic Minecraft bitmap advance
        int rightX = w - 1;
        if (((out.getRGB(rightX, 0) >>> 24) & 0xFF) == 0) {
            out.setRGB(rightX, 0, 0x01000000);
        }
        return out;
    }

    private static BufferedImage buildMissingFrame(int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(30, 41, 59, 220));
        g.fillRect(0, 0, w, h);
        g.setColor(new Color(168, 85, 247, 230));
        g.drawRect(0, 0, w - 1, h - 1);
        g.drawLine(0, 0, w - 1, h - 1);
        g.dispose();
        return img;
    }

    private static BufferedImage copyImage(BufferedImage src) {
        BufferedImage copy = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = copy.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return copy;
    }

    private static Node findChild(Node parent, String name) {
        if (parent == null) return null;
        NodeList list = parent.getChildNodes();
        for (int i = 0; i < list.getLength(); i++) {
            Node child = list.item(i);
            if (name.equals(child.getNodeName())) {
                return child;
            }
        }
        return null;
    }

    private static int attrInt(Node node, String attr, int def) {
        String s = attrStr(node, attr, null);
        if (s == null) return def;
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException ignored) {
            return def;
        }
    }

    private static String attrStr(Node node, String attr, String def) {
        NamedNodeMap attrs = node.getAttributes();
        if (attrs == null) return def;
        Node n = attrs.getNamedItem(attr);
        return n != null ? n.getNodeValue() : def;
    }
}
