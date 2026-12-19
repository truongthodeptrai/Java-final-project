package admin;

import common.DBConnection;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;

public class DashboardPanel extends JPanel {

    private static final Color BACKGROUND_COLOR = new Color(245, 247, 250);
    private static final Color CARD_COLOR = Color.WHITE;
    private static final Color TEXT_COLOR = new Color(30, 45, 65);
    private static final Color BLUE_COLOR = new Color(45, 105, 190);

    private final JLabel[] valueLabels = new JLabel[4];
    private final JLabel[] detailLabels = new JLabel[4];
    private final JLabel statusLabel = new JLabel(" ");
    private final JButton refreshButton = new JButton("Làm mới");
    private final DefaultTableModel loginModel = new DefaultTableModel(
            new String[]{"Tên đăng nhập", "Họ và tên", "Thời gian đăng nhập"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private SwingWorker<DashboardData, Void> worker;

    public DashboardPanel() {
        setLayout(new BorderLayout(0, 25));
        setBackground(BACKGROUND_COLOR);
        setBorder(BorderFactory.createEmptyBorder(30, 35, 30, 35));

        add(createHeading(), BorderLayout.NORTH);
        JPanel mainContent = new JPanel(new BorderLayout(0, 25));
        mainContent.setBackground(BACKGROUND_COLOR);
        mainContent.add(createStatistics(), BorderLayout.NORTH);
        mainContent.add(createRecentLogin(), BorderLayout.CENTER);
        add(mainContent, BorderLayout.CENTER);

        statusLabel.setFont(new Font("Arial", Font.PLAIN, 12));
        add(statusLabel, BorderLayout.SOUTH);
        refreshData();
    }

    private JPanel createHeading() {
        JPanel heading = new JPanel(new BorderLayout());
        heading.setBackground(BACKGROUND_COLOR);
        JPanel text = new JPanel();
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.setBackground(BACKGROUND_COLOR);

        JLabel title = new JLabel("Bảng điều khiển");
        title.setFont(new Font("Arial", Font.BOLD, 28));
        title.setForeground(TEXT_COLOR);
        JLabel description = new JLabel("Tổng quan hệ thống ChatAdmin");
        description.setFont(new Font("Arial", Font.PLAIN, 14));
        description.setForeground(Color.GRAY);
        text.add(title);
        text.add(Box.createVerticalStrut(8));
        text.add(description);
        heading.add(text, BorderLayout.CENTER);
        refreshButton.addActionListener(e -> refreshData());
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        actions.setOpaque(false);
        actions.add(refreshButton);
        heading.add(actions, BorderLayout.EAST);
        return heading;
    }

    private JPanel createStatistics() {
        JPanel panel = new JPanel(new GridLayout(1, 4, 15, 0));
        panel.setBackground(BACKGROUND_COLOR);

        // Bốn chỉ tiêu đúng theo giá trị trả về của fn_dashboard_stats().
        panel.add(createStatisticCard(0, "Tổng số người dùng", "Tăng trưởng 30 ngày"));
        panel.add(createStatisticCard(1, "Hoạt động hôm nay", "So với hôm qua"));
        panel.add(createStatisticCard(2, "Nhóm trò chuyện", "Tổng số nhóm"));
        panel.add(createStatisticCard(3, "Spam chờ xử lý", "Báo cáo đang chờ"));
        return panel;
    }

    private JPanel createStatisticCard(int index, String title, String description) {
        JPanel card = new JPanel();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBackground(CARD_COLOR);
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(225, 230, 238)),
                BorderFactory.createEmptyBorder(17, 13, 17, 13)));

        JLabel titleLabel = new JLabel(title);
        titleLabel.setFont(new Font("Arial", Font.PLAIN, 13));
        titleLabel.setForeground(Color.GRAY);

        valueLabels[index] = new JLabel("—");
        valueLabels[index].setFont(new Font("Arial", Font.BOLD, 28));
        valueLabels[index].setForeground(BLUE_COLOR);

        detailLabels[index] = new JLabel(description);
        detailLabels[index].setFont(new Font("Arial", Font.PLAIN, 12));
        detailLabels[index].setForeground(Color.GRAY);

        card.add(titleLabel);
        card.add(Box.createVerticalStrut(12));
        card.add(valueLabels[index]);
        card.add(Box.createVerticalStrut(8));
        card.add(detailLabels[index]);
        return card;
    }

    private JPanel createRecentLogin() {
        JPanel panel = new JPanel(new BorderLayout(0, 15));
        panel.setBackground(CARD_COLOR);
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(225, 230, 238)),
                BorderFactory.createEmptyBorder(20, 20, 20, 20)));

        JLabel title = new JLabel("Đăng nhập thành công gần đây");
        title.setFont(new Font("Arial", Font.BOLD, 18));
        title.setForeground(TEXT_COLOR);
        panel.add(title, BorderLayout.NORTH);

        JTable table = AdminTableStyle.create(loginModel,
                new int[]{125, 200, 340},                 // Tên đăng nhập
                new int[]{145, 270, Integer.MAX_VALUE},   // Họ và tên
                new int[]{160, 190, 230});                // Thời gian đăng nhập
        table.setFillsViewportHeight(true);
        table.setRowHeight(40);
        table.setFont(new Font("Arial", Font.PLAIN, 13));
        table.getTableHeader().setFont(new Font("Arial", Font.BOLD, 13));
        table.getTableHeader().setBackground(new Color(240, 243, 248));
        table.setSelectionBackground(new Color(225, 235, 250));
        table.setShowVerticalLines(false);
        table.setGridColor(new Color(235, 238, 243));

        JScrollPane scrollPane = new JScrollPane(table);
        scrollPane.setBorder(BorderFactory.createEmptyBorder());
        panel.add(scrollPane, BorderLayout.CENTER);
        return panel;
    }

    record DashboardData(long totalUsers, BigDecimal totalUsersGrowth,
                         long activeToday, BigDecimal activeGrowth,
                         long totalGroups, long pendingSpam, List<Object[]> recentLogins) {}

    static DashboardData queryDashboard(Connection conn) throws SQLException {
        long users;
        long active;
        long groups;
        long spam;
        BigDecimal userGrowth;
        BigDecimal activeGrowth;

        String statsSql = "SELECT total_users, total_users_growth_pct, active_users_today, "
                + "active_users_growth_pct, total_groups, pending_spam_reports "
                + "FROM fn_dashboard_stats()";
        try (PreparedStatement ps = conn.prepareStatement(statsSql);
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                throw new SQLException("fn_dashboard_stats() không trả về dữ liệu.");
            }
            users = rs.getLong("total_users");
            userGrowth = rs.getBigDecimal("total_users_growth_pct");
            active = rs.getLong("active_users_today");
            activeGrowth = rs.getBigDecimal("active_users_growth_pct");
            groups = rs.getLong("total_groups");
            spam = rs.getLong("pending_spam_reports");
        }

        List<Object[]> logins = new ArrayList<>();
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
        String loginSql = "SELECT username, full_name, logged_in_at FROM v_login_list "
                + "WHERE is_success = TRUE ORDER BY logged_in_at DESC, id DESC LIMIT 10";
        try (PreparedStatement ps = conn.prepareStatement(loginSql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Timestamp time = rs.getTimestamp("logged_in_at");
                logins.add(new Object[]{
                        rs.getString("username"),
                        rs.getString("full_name"),
                        time == null ? "" : formatter.format(time.toLocalDateTime())
                });
            }
        }
        return new DashboardData(users, userGrowth, active, activeGrowth, groups, spam, logins);
    }

    public void refreshData() {
        if (worker != null && !worker.isDone()) {
            return;
        }
        refreshButton.setEnabled(false);
        for (JLabel value : valueLabels) {
            value.setText("—");
        }
        detailLabels[0].setText("Tăng trưởng 30 ngày");
        detailLabels[1].setText("So với hôm qua");
        loginModel.setRowCount(0);
        statusLabel.setForeground(Color.GRAY);
        statusLabel.setText("Đang tải dữ liệu...");

        worker = new SwingWorker<>() {
            @Override
            protected DashboardData doInBackground() throws SQLException {
                try (Connection conn = DBConnection.getConnection()) {
                    return queryDashboard(conn);
                }
            }

            @Override
            protected void done() {
                if (worker != this) {
                    return;
                }
                try {
                    DashboardData data = get();
                    NumberFormat format = NumberFormat.getIntegerInstance(
                            Locale.forLanguageTag("vi-VN"));
                    valueLabels[0].setText(format.format(data.totalUsers()));
                    valueLabels[1].setText(format.format(data.activeToday()));
                    valueLabels[2].setText(format.format(data.totalGroups()));
                    valueLabels[3].setText(format.format(data.pendingSpam()));
                    detailLabels[0].setText("30 ngày: " + growthText(data.totalUsersGrowth()));
                    detailLabels[1].setText("Hôm qua: " + growthText(data.activeGrowth()));
                    detailLabels[0].setToolTipText("Thay đổi so với 30 ngày trước; — nếu mốc trước bằng 0.");
                    detailLabels[1].setToolTipText("Thay đổi so với hôm qua; — nếu hôm qua bằng 0.");
                    for (Object[] login : data.recentLogins()) {
                        loginModel.addRow(login);
                    }
                    statusLabel.setText(data.recentLogins().isEmpty()
                            ? "Chưa có lịch sử đăng nhập thành công." : "Hiển thị tối đa 10 lượt đăng nhập mới nhất.");
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    showLoadError();
                } catch (ExecutionException ex) {
                    ex.getCause().printStackTrace();
                    showLoadError();
                } finally {
                    refreshButton.setEnabled(true);
                }
            }
        };
        worker.execute();
    }

    // Hàm SQL trả NULL khi kỳ trước có 0 người; không được hiển thị thành 0%.
    static String growthText(BigDecimal growth) {
        if (growth == null) {
            return "—";
        }
        NumberFormat numberFormat = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));
        numberFormat.setMinimumFractionDigits(1);
        numberFormat.setMaximumFractionDigits(1);
        return (growth.signum() > 0 ? "+" : "") + numberFormat.format(growth) + "%";
    }

    private void showLoadError() {
        statusLabel.setForeground(new Color(170, 45, 45));
        statusLabel.setText("Không thể tải dữ liệu. Kiểm tra kết nối PostgreSQL rồi bấm Làm mới.");
    }
}
