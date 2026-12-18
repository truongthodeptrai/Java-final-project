package admin;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.util.function.Consumer;

public class Sidebar extends JPanel {

    private final Color SIDEBAR_COLOR = new Color(23, 37, 61);
    private final Color TEXT_COLOR = Color.WHITE;
    private final Color SELECTED_COLOR = new Color(45, 70, 105);

    private final JPanel navigationPanel = new JPanel();
    private JButton selectedButton;

    // Avatar vector 32px, vẽ mượt bằng Java2D và không cần asset bên ngoài.
    private static class UserIcon implements Icon {

        private static final int SIZE = 32;

        @Override
        public int getIconWidth() {
            return SIZE;
        }

        @Override
        public int getIconHeight() {
            return SIZE;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.translate(x, y);
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                        RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,
                        RenderingHints.VALUE_STROKE_PURE);

                // Nền avatar tròn, đồng bộ với bảng màu xanh của Sidebar.
                Ellipse2D circle = new Ellipse2D.Double(0.8, 0.8, 30.4, 30.4);
                g2.setColor(new Color(46, 97, 165));
                g2.fill(circle);
                g2.setColor(new Color(102, 151, 216));
                g2.setStroke(new BasicStroke(1.2f));
                g2.draw(circle);

                // Ký hiệu người dùng: đầu tròn và đường vai mềm, cân đối.
                g2.setColor(new Color(248, 251, 255));
                g2.setStroke(new BasicStroke(1.85f,
                        BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.draw(new Ellipse2D.Double(11.4, 6.4, 9.2, 9.2));

                Path2D shoulders = new Path2D.Double();
                shoulders.moveTo(7.8, 24.7);
                shoulders.lineTo(7.8, 22.9);
                shoulders.curveTo(7.8, 19.8, 11.2, 17.9, 16.0, 17.9);
                shoulders.curveTo(20.8, 17.9, 24.2, 19.8, 24.2, 22.9);
                shoulders.lineTo(24.2, 24.7);
                g2.draw(shoulders);
            } finally {
                g2.dispose();
            }
        }
    }

    public Sidebar(Consumer<String> navigation, String username, Runnable onLogout) {
        setLayout(new BorderLayout());
        setBackground(SIDEBAR_COLOR);
        setPreferredSize(new Dimension(240, 0));

        navigationPanel.setLayout(new BoxLayout(navigationPanel, BoxLayout.Y_AXIS));
        navigationPanel.setBackground(SIDEBAR_COLOR);

        // Khu vực menu điều hướng.
        addMenuItem("Bảng điều khiển", "dashboard", navigation);

        addSectionTitle("QUẢN LÝ NGƯỜI DÙNG");
        addMenuItem("Người dùng", "users", navigation);
        addMenuItem("Lịch sử đăng nhập", "login", navigation);

        addSectionTitle("NHÓM VÀ BÁO CÁO");
        addMenuItem("Nhóm trò chuyện", "groups", navigation);
        addMenuItem("Báo cáo spam", "spam", navigation);

        addSectionTitle("THỐNG KÊ");
        addMenuItem("Đăng ký mới", "registrations", navigation);
        addMenuItem("Biểu đồ đăng ký mới", "registration_chart", navigation);
        addMenuItem("Thống kê bạn bè", "friends", navigation);
        addMenuItem("Hoạt động người dùng", "activity", navigation);
        addMenuItem("Biểu đồ hoạt động", "activity_chart", navigation);

        // Khi thu nhỏ cửa sổ, menu điều hướng có thể cuộn.
        // Khu vực tài khoản vẫn luôn nằm dưới cùng bên trái.
        JScrollPane scroll = new JScrollPane(navigationPanel,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setBackground(SIDEBAR_COLOR);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        add(scroll, BorderLayout.CENTER);

        add(createAccountMenu(username, onLogout), BorderLayout.SOUTH);
    }

    private JPanel createAccountMenu(String username, Runnable onLogout) {
        JPanel footer = new JPanel(new BorderLayout());
        footer.setBackground(SIDEBAR_COLOR);
        footer.setBorder(BorderFactory.createMatteBorder(
                1, 0, 0, 0, new Color(49, 65, 88)));

        JButton accountButton = new JButton("Admin: " + username + "  ▴", new UserIcon());
        accountButton.setFont(new Font("Arial", Font.BOLD, 13));
        accountButton.setForeground(Color.LIGHT_GRAY);
        accountButton.setBackground(SIDEBAR_COLOR);
        accountButton.setHorizontalAlignment(SwingConstants.LEFT);
        accountButton.setIconTextGap(10);
        accountButton.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        accountButton.setBorderPainted(false);
        accountButton.setOpaque(true);
        accountButton.setFocusPainted(false);
        accountButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        accountButton.setToolTipText("Admin: " + username + " — mở menu tài khoản");
        accountButton.getAccessibleContext().setAccessibleName("Menu tài khoản Admin: " + username);

        // Popup mở lên trên để không bị khuất ở cạnh dưới cửa sổ.
        JPopupMenu accountMenu = new JPopupMenu();
        JMenuItem logout = new JMenuItem("Đăng xuất");
        logout.setFont(new Font("Arial", Font.PLAIN, 14));
        logout.setForeground(new Color(160, 45, 45));
        logout.addActionListener(e -> onLogout.run());
        accountMenu.add(logout);

        accountButton.setComponentPopupMenu(accountMenu);
        accountButton.addActionListener(e -> {
            if (accountMenu.isVisible()) {
                accountMenu.setVisible(false);
                return;
            }
            Dimension size = accountMenu.getPreferredSize();
            accountMenu.setPopupSize(Math.max(accountButton.getWidth(), size.width), size.height);
            accountMenu.show(accountButton, 0, -size.height);
        });

        footer.add(accountButton, BorderLayout.CENTER);
        return footer;
    }

    private void addSectionTitle(String title) {
        JLabel label = new JLabel(title);
        label.setFont(new Font("Arial", Font.BOLD, 11));
        label.setForeground(new Color(150, 165, 185));
        label.setBorder(BorderFactory.createEmptyBorder(20, 20, 8, 10));
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        navigationPanel.add(label);
    }

    private void addMenuItem(String title, String page, Consumer<String> navigation) {
        JButton button = new JButton(title);
        button.setFont(new Font("Arial", Font.PLAIN, 14));
        button.setForeground(TEXT_COLOR);
        button.setBackground(SIDEBAR_COLOR);
        button.setHorizontalAlignment(SwingConstants.LEFT);
        button.setBorder(BorderFactory.createEmptyBorder(12, 25, 12, 10));
        button.setFocusPainted(false);
        button.setBorderPainted(false);
        button.setOpaque(true);
        button.setMaximumSize(new Dimension(Integer.MAX_VALUE, 45));
        button.setAlignmentX(Component.LEFT_ALIGNMENT);

        // Dashboard được chọn mặc định khi vừa đăng nhập.
        if ("dashboard".equals(page)) {
            selectedButton = button;
            button.setBackground(SELECTED_COLOR);
        }

        button.addActionListener(e -> {
            if (selectedButton != null) {
                selectedButton.setBackground(SIDEBAR_COLOR);
            }
            selectedButton = button;
            selectedButton.setBackground(SELECTED_COLOR);
            navigation.accept(page);
        });

        navigationPanel.add(button);
    }
}
