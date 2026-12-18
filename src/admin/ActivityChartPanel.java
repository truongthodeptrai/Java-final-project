package admin;

import common.DBConnection;

import javax.swing.*;
import java.awt.*;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Year;
import java.util.Arrays;
import java.util.Collections;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;

public class ActivityChartPanel extends JPanel {

    private static final Color BACKGROUND_COLOR = new Color(245, 247, 250);
    private static final Color TEXT_COLOR = new Color(30, 45, 65);
    private static final Color BAR_COLOR = new Color(45, 105, 190);

    private final JComboBox<Integer> yearComboBox = new JComboBox<>();
    private final JLabel chartTitle = new JLabel();
    private final JLabel statusLabel = new JLabel(" ");
    private final BarChart barChart = new BarChart();

    private long[] activeUsers = new long[12];
    private boolean hasData;
    private boolean updatingYears;
    private SwingWorker<ChartData, Void> chartWorker;

    public ActivityChartPanel() {
        setLayout(new BorderLayout(0, 25));
        setBackground(BACKGROUND_COLOR);
        setBorder(BorderFactory.createEmptyBorder(30, 35, 30, 35));

        add(createHeading(), BorderLayout.NORTH);

        JPanel chartContainer = new JPanel(new BorderLayout(0, 20));
        chartContainer.setBackground(Color.WHITE);
        chartContainer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(225, 230, 238)),
                BorderFactory.createEmptyBorder(20, 20, 20, 20)));

        JPanel filterPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        filterPanel.setBackground(Color.WHITE);
        filterPanel.add(new JLabel("Chọn năm:"));
        yearComboBox.setFont(new Font("Arial", Font.PLAIN, 14));

        // Luôn có năm hiện tại và những năm gần đây, kể cả khi chưa có log.
        int currentYear = Year.now().getValue();
        for (int year = currentYear; year >= 2020; year--) {
            yearComboBox.addItem(year);
        }
        if (yearComboBox.getItemCount() == 0) {
            yearComboBox.addItem(currentYear);
        }
        filterPanel.add(yearComboBox);
        JButton refreshButton = new JButton("Làm mới");
        refreshButton.addActionListener(e -> refreshData());
        filterPanel.add(refreshButton);

        chartTitle.setFont(new Font("Arial", Font.BOLD, 18));
        chartTitle.setForeground(TEXT_COLOR);

        JPanel headerPanel = new JPanel(new BorderLayout(0, 15));
        headerPanel.setBackground(Color.WHITE);
        headerPanel.add(filterPanel, BorderLayout.NORTH);
        headerPanel.add(chartTitle, BorderLayout.SOUTH);

        chartContainer.add(headerPanel, BorderLayout.NORTH);
        chartContainer.add(barChart, BorderLayout.CENTER);
        statusLabel.setFont(new Font("Arial", Font.PLAIN, 12));
        statusLabel.setForeground(Color.GRAY);
        chartContainer.add(statusLabel, BorderLayout.SOUTH);
        add(chartContainer, BorderLayout.CENTER);

        yearComboBox.addActionListener(e -> {
            if (!updatingYears) {
                refreshData();
            }
        });
        refreshData();
    }

    private JPanel createHeading() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBackground(BACKGROUND_COLOR);

        JLabel title = new JLabel("Thống kê hoạt động");
        title.setFont(new Font("Arial", Font.BOLD, 28));
        title.setForeground(TEXT_COLOR);

        JLabel description = new JLabel("Số người dùng có mở ứng dụng theo từng tháng");
        description.setFont(new Font("Arial", Font.PLAIN, 14));
        description.setForeground(Color.GRAY);
        panel.add(title);
        panel.add(Box.createVerticalStrut(8));
        panel.add(description);
        return panel;
    }

    // Đọc BIGINT và ánh xạ tháng 1..12 vào mảng (tháng thiếu có giá trị 0).
    static long[] queryMonthlyActiveUsers(Connection conn, int year) throws SQLException {
        long[] counts = new long[12];
        String sql = "SELECT month, active_user_count "
                + "FROM fn_active_users_by_month(?) ORDER BY month";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, year);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int month = rs.getInt("month");
                    if (month >= 1 && month <= 12) {
                        counts[month - 1] = rs.getLong("active_user_count");
                    }
                }
            }
        }
        return counts;
    }

    private record ChartData(long[] counts, TreeSet<Integer> years) {}

    // Chạy JDBC ngoài Event Dispatch Thread để Swing vẫn phản hồi.
    public void refreshData() {
        Integer selectedYear = (Integer) yearComboBox.getSelectedItem();
        if (selectedYear == null) {
            return;
        }

        if (chartWorker != null && !chartWorker.isDone()) {
            chartWorker.cancel(true);
        }
        hasData = false;
        chartTitle.setText("Người dùng hoạt động theo tháng - " + selectedYear);
        statusLabel.setForeground(Color.GRAY);
        statusLabel.setText("Đang tải dữ liệu...");
        barChart.repaint();

        chartWorker = new SwingWorker<>() {
            @Override
            protected ChartData doInBackground() throws SQLException {
                TreeSet<Integer> years = new TreeSet<>(Collections.reverseOrder());
                int currentYear = Year.now().getValue();
                for (int year = currentYear; year >= 2020; year--) {
                    years.add(year);
                }
                years.add(currentYear);
                years.add(selectedYear);

                try (Connection conn = DBConnection.getConnection()) {
                    // Bổ sung các năm thực sự có dữ liệu, kể cả trước năm 2020.
                    String sql = "SELECT DISTINCT EXTRACT(YEAR FROM opened_at)::int AS year "
                            + "FROM app_open_logs";
                    try (PreparedStatement ps = conn.prepareStatement(sql);
                         ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            years.add(rs.getInt("year"));
                        }
                    }
                    return new ChartData(queryMonthlyActiveUsers(conn, selectedYear), years);
                }
            }

            @Override
            protected void done() {
                // Nếu người dùng đã đổi năm, bỏ qua kết quả cũ đến muộn.
                if (chartWorker != this || isCancelled()) {
                    return;
                }
                try {
                    ChartData data = get();
                    activeUsers = data.counts();
                    updatingYears = true;
                    try {
                        yearComboBox.setModel(new DefaultComboBoxModel<>(
                                data.years().toArray(new Integer[0])));
                        yearComboBox.setSelectedItem(selectedYear);
                    } finally {
                        updatingYears = false;
                    }
                    hasData = true;
                    boolean empty = Arrays.stream(activeUsers).allMatch(count -> count == 0);
                    statusLabel.setText(empty
                            ? "Không có lượt mở ứng dụng được ghi nhận trong năm này."
                            : "Mỗi người dùng chỉ được tính một lần trong mỗi tháng.");
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    showLoadError();
                } catch (ExecutionException ex) {
                    ex.getCause().printStackTrace();
                    showLoadError();
                }
                barChart.repaint();
            }
        };
        chartWorker.execute();
    }

    private void showLoadError() {
        hasData = false;
        statusLabel.setForeground(new Color(170, 45, 45));
        statusLabel.setText("Không thể tải dữ liệu. Kiểm tra kết nối PostgreSQL rồi bấm Làm mới.");
    }

    // Vẽ bằng Java2D, không cần thêm thư viện biểu đồ.
    private class BarChart extends JPanel {
        BarChart() {
            setBackground(Color.WHITE);
            setPreferredSize(new Dimension(800, 450));
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                        RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setFont(new Font("Arial", Font.PLAIN, 12));

                if (!hasData) {
                    return; // Không biểu diễn lỗi/đang tải thành các tháng bằng 0.
                }

                long max = Arrays.stream(activeUsers).max().orElse(0);
                double yStep = Math.max(1, Math.ceil(max / 5.0));
                double yMax = yStep * 5;
                int left = Math.max(70, g2.getFontMetrics().stringWidth(
                        Long.toString((long) yMax)) + 24);
                int right = 30;
                int top = 40;
                int bottom = 65;
                int width = getWidth();
                int height = getHeight();
                int chartWidth = width - left - right;
                int chartHeight = height - top - bottom;
                if (chartWidth < 12 || chartHeight <= 0) {
                    return;
                }
                int baseline = top + chartHeight;

                // Trục tung: số người dùng; 5 khoảng chia tự động.
                for (int i = 0; i <= 5; i++) {
                    String label = Long.toString((long) (i * yStep));
                    int y = baseline - i * chartHeight / 5;
                    g2.setColor(new Color(225, 230, 238));
                    g2.drawLine(left, y, width - right, y);
                    g2.setColor(Color.GRAY);
                    g2.drawString(label, left - 10 - g2.getFontMetrics().stringWidth(label), y + 4);
                }
                g2.setColor(TEXT_COLOR);
                g2.drawLine(left, top, left, baseline);
                g2.drawLine(left, baseline, width - right, baseline);

                // Trục hoành: luôn đủ 12 tháng, kể cả tháng có 0 người.
                double slot = chartWidth / 12.0;
                int barWidth = Math.max(1, Math.min(45, (int) (slot * 0.5)));
                for (int i = 0; i < 12; i++) {
                    long count = activeUsers[i];
                    int center = left + (int) ((i + 0.5) * slot);
                    int barHeight = count > 0
                            ? Math.max(1, (int) Math.round(count / yMax * chartHeight)) : 0;
                    int y = baseline - barHeight;
                    if (barHeight > 0) {
                        g2.setColor(BAR_COLOR);
                        g2.fillRoundRect(center - barWidth / 2, y, barWidth, barHeight, 8, 8);
                    }
                    g2.setColor(TEXT_COLOR);
                    drawCentered(g2, Long.toString(count), center, y - 8);
                    g2.setColor(Color.GRAY);
                    drawCentered(g2, "Thg " + (i + 1), center, baseline + 25);
                }
                g2.setColor(TEXT_COLOR);
                g2.drawString("Số người dùng", 10, 20);
                drawCentered(g2, "Tháng", left + chartWidth / 2, height - 5);
            } finally {
                g2.dispose();
            }
        }

        private void drawCentered(Graphics2D g2, String text, int x, int y) {
            g2.drawString(text, x - g2.getFontMetrics().stringWidth(text) / 2, y);
        }
    }
}
