package holmes.darkgui.holmesInterface;

import holmes.utilities.Tools;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;

/**
 * Klasa nowych przycisków Holmesa, wymaga grafik dla: normalnego stanu, myszy nad przyciskiem oraz klikniętego.
 */
public class HolmesRoundedButton extends JButton {
    private ImageIcon normal;
    private ImageIcon hover;
    private ImageIcon clicked;

    private JLabel title;

    public HolmesRoundedButton(String text, String normalName, String howerName, String clickedName) {
        setLayout(new BorderLayout());
        Dimension size = getPreferredSize();
        size.width = size.height = Math.max(size.width, size.height);
        setPreferredSize(size);
        setContentAreaFilled(false);
        setFocusPainted(false);

        loadBackground(normalName, howerName, clickedName);

        title = new JLabel(text);
        title.setHorizontalAlignment(JLabel.CENTER);
        add(title, BorderLayout.CENTER);
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (title != null) title.setEnabled(enabled);
    }

    public void setNewText(String text) {
        title.setText(text);
    }

    public void repaintBackground(String normalName, String howerName, String clickedName) {
        loadBackground(normalName, howerName, clickedName);
    }

    private void loadBackground(String normalName, String howerName, String clickedName) {
        normal = Tools.getResIcon22("/buttons/"+normalName);
        hover = Tools.getResIcon22("/buttons/"+howerName);
        clicked = Tools.getResIcon22("/buttons/"+clickedName);
        updateIcons();
    }

    @Override
    public void setBounds(int x, int y, int width, int height) {
        boolean resized = getWidth() != width || getHeight() != height;
        super.setBounds(x, y, width, height);
        if (resized)
            updateIcons();
    }

    // Swing sam wybiera stan przycisku. Malowanie nie zmienia ikony i nie zleca kolejnego przeskalowania.
    private void updateIcons() {
        if (normal == null || getWidth() <= 0 || getHeight() <= 0)
            return;
        setIcon(resizeIcon(normal));
        setRolloverIcon(resizeIcon(hover));
        setPressedIcon(resizeIcon(clicked));
    }

    private ImageIcon resizeIcon(ImageIcon icon) {
        if (icon.getImage() == null)
            return icon;
        // Bufor ARGB eliminuje asynchroniczny filtr SCALE_SMOOTH przy PNG z paletą i przezroczystością.
        BufferedImage image = new BufferedImage(getWidth(), getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(icon.getImage(), 0, 0, image.getWidth(), image.getHeight(), null);
        } finally {
            g.dispose();
        }
        return new ImageIcon(image);
    }

    @Override
    protected void paintBorder(Graphics g) {
        if (isFocusPainted() && hasFocus()) {
            g.setColor(new Color(0x4470a4));
            g.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, getHeight(), getHeight());
        }
    }
}