package com.burphelper.feature.screenshot;

import junit.framework.TestCase;

import java.awt.Color;
import java.awt.image.BufferedImage;

public class AnnotationEditorTest extends TestCase {

    public void testBorderWrapsImageWithoutCoveringIt() {
        BufferedImage img = new BufferedImage(4, 3, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < 4; x++) {
            for (int y = 0; y < 3; y++) {
                img.setRGB(x, y, Color.WHITE.getRGB());
            }
        }
        BufferedImage framed = AnnotationEditor.withBorder(img, 2);

        assertEquals(8, framed.getWidth());
        assertEquals(7, framed.getHeight());
        assertEquals(Color.BLACK.getRGB(), framed.getRGB(0, 0));
        assertEquals(Color.BLACK.getRGB(), framed.getRGB(1, 6));
        assertEquals(Color.BLACK.getRGB(), framed.getRGB(7, 3));
        assertEquals(Color.WHITE.getRGB(), framed.getRGB(2, 2));
        assertEquals(Color.WHITE.getRGB(), framed.getRGB(5, 4));
    }
}
