package admin;

import common.DBConnection;
import common.PasswordUtil;

import javax.swing.*;
import java.awt.*;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;

public class MainFrame extends JFrame {

    private final CardLayout cardLayout = new CardLayout();
    private final JPanel contentPanel = new JPanel(cardLayout);
    private final Map<String, JPanel> pages = new HashMap<>();
    private static final Color BACKGROUND_COLOR = new Color(245, 247, 250);

    // Chỉ tạo MainFrame sau khi xác thực Admin thành công.
    private MainFrame(String username) {
        setTitle("ChatAdmin - Hệ thống quản trị");
        setSize(1400, 850);
        setMinimumSize(new Dimension(1100, 700));
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout());

        add(new Sidebar(this::showPage, username, this::logout), BorderLayout.WEST);

        JPanel mainArea = new JPanel(new BorderLayout());
        mainArea.setBackground(BACKGROUND_COLOR);
        mainArea.add(createHeader(), BorderLayout.NORTH);
        contentPanel.setBackground(BACKGROUND_COLOR);
        mainArea.add(contentPanel, BorderLayout.CENTER);
        add(mainArea, BorderLayout.CENTER);

        showPage("dashboard");
    }

    private JPanel createHeader() {
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(Color.WHITE);
        header.setBorder(BorderFactory.createEmptyBorder(20, 30, 20, 30));

        JLabel title = new JLabel("Trang quản trị");
        title.setFont(new Font("Arial", Font.BOLD, 20));
        title.setForeground(new Color(30, 45, 65));
        header.add(title, BorderLayout.WEST);
        return header;
    }

    // Kết thúc phiên giao diện hiện tại và yêu cầu xác thực lại.
    private void logout() {
        if (!isDisplayable()) {
            return;
        }
        dispose();
        contentPanel.removeAll();
        pages.clear();
        SwingUtilities.invokeLater(MainFrame::showLoginAndOpen);
    }

    private void showPage(String page) {
        // Tạo trang khi mở lần đầu để không tải đồng loạt mọi truy vấn sau đăng nhập.
        JPanel panel = pages.get(page);
        if (panel == null) {
            panel = switch (page) {
                case "dashboard" -> new DashboardPanel();
                case "users" -> new UserPanel();
                case "login" -> new LoginHistoryPanel();
                case "friends" -> new FriendStatisticsPanel();
                case "groups" -> new GroupPanel();
                case "spam" -> new SpamReportPanel();
                case "registrations" -> new NewUserPanel();
                case "registration_chart" -> new RegistrationChartPanel();
                case "activity" -> new ActivityPanel();
                case "activity_chart" -> new ActivityChartPanel();
                default -> null;
            };
            if (panel == null) {
                return;
            }
            pages.put(page, panel);
            contentPanel.add(panel, page);
        } else if (panel instanceof DashboardPanel dashboard) {
            dashboard.refreshData();
        } else if (panel instanceof ActivityChartPanel chart) {
            chart.refreshData();
        }
        cardLayout.show(contentPanel, page);
    }

    // Xác thực độc lập với đăng nhập User: không cần sinh/đổi khóa E2EE,
    // không tạo app_open_logs (chỉ thống kê lượt mở ứng dụng Chat của User).
    static String authenticateAdmin(Connection conn, String username, String password)
            throws SQLException {
        String sql = "SELECT username, password_hash FROM users "
                + "WHERE lower(username) = lower(?) AND is_admin = TRUE "
                + "AND status = 'active' AND deleted_at IS NULL";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && PasswordUtil.verifyPassword(password, rs.getString("password_hash"))) {
                    return rs.getString("username");
                }
            }
        }
        return null;
    }

    public static void showLoginAndOpen() {
        JDialog dialog = new JDialog((Frame) null, "Đăng nhập ChatAdmin", true);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setResizable(false);

        JPanel body = new JPanel(new BorderLayout(0, 18));
        body.setBorder(BorderFactory.createEmptyBorder(24, 24, 20, 24));
        JLabel heading = new JLabel("Đăng nhập quản trị viên");
        heading.setFont(new Font("Arial", Font.BOLD, 22));
        body.add(heading, BorderLayout.NORTH);

        JPanel fields = new JPanel(new GridLayout(4, 1, 0, 6));
        JTextField usernameField = new JTextField(28);
        JPasswordField passwordField = new JPasswordField(28);
        fields.add(new JLabel("Tên đăng nhập"));
        fields.add(usernameField);
        fields.add(new JLabel("Mật khẩu"));
        fields.add(passwordField);
        body.add(fields, BorderLayout.CENTER);

        JLabel status = new JLabel("Chỉ dành cho tài khoản có quyền Admin.");
        status.setForeground(Color.GRAY);
        JButton loginButton = new JButton("Đăng nhập");
        JButton cancelButton = new JButton("Thoát");
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.add(cancelButton);
        buttons.add(loginButton);

        JPanel bottom = new JPanel(new BorderLayout(0, 12));
        bottom.add(status, BorderLayout.CENTER);
        bottom.add(buttons, BorderLayout.SOUTH);
        body.add(bottom, BorderLayout.SOUTH);

        String[] authenticatedUser = new String[1];
        cancelButton.addActionListener(e -> dialog.dispose());
        loginButton.addActionListener(e -> {
            String username = usernameField.getText().trim();
            char[] password = passwordField.getPassword();
            passwordField.setText("");
            if (username.isEmpty() || password.length == 0) {
                Arrays.fill(password, '\0');
                status.setForeground(new Color(170, 45, 45));
                status.setText("Vui lòng nhập tên đăng nhập và mật khẩu.");
                return;
            }

            usernameField.setEnabled(false);
            passwordField.setEnabled(false);
            loginButton.setEnabled(false);
            status.setForeground(Color.GRAY);
            status.setText("Đang xác thực...");

            new SwingWorker<String, Void>() {
                @Override
                protected String doInBackground() throws SQLException {
                    try (Connection conn = DBConnection.getConnection()) {
                        return authenticateAdmin(conn, username, new String(password));
                    } finally {
                        Arrays.fill(password, '\0');
                    }
                }

                @Override
                protected void done() {
                    if (!dialog.isDisplayable()) {
                        return; // Người dùng đóng hộp thoại trong lúc xác thực.
                    }
                    try {
                        String user = get();
                        if (user != null) {
                            authenticatedUser[0] = user;
                            dialog.dispose();
                            return;
                        }
                        status.setForeground(new Color(170, 45, 45));
                        status.setText("Sai thông tin hoặc tài khoản không có quyền Admin.");
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        loginError();
                    } catch (ExecutionException ex) {
                        ex.getCause().printStackTrace();
                        loginError();
                    } finally {
                        usernameField.setEnabled(true);
                        passwordField.setEnabled(true);
                        loginButton.setEnabled(true);
                        passwordField.requestFocusInWindow();
                    }
                }

                private void loginError() {
                    status.setForeground(new Color(170, 45, 45));
                    status.setText("Không thể xác thực. Kiểm tra kết nối PostgreSQL.");
                }
            }.execute();
        });

        dialog.setContentPane(body);
        dialog.getRootPane().setDefaultButton(loginButton);
        dialog.pack();
        dialog.setSize(Math.max(480, dialog.getWidth()), dialog.getHeight());
        dialog.setLocationRelativeTo(null);
        dialog.setVisible(true);

        if (authenticatedUser[0] != null) {
            new MainFrame(authenticatedUser[0]).setVisible(true);
        }
    }
}
