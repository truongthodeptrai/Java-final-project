
package admin;

import common.DBConnection;

import javax.swing.*;
import java.awt.*;
import java.sql.*;
import java.time.Year;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class RegistrationChartPanel extends JPanel {

    private final Color BACKGROUND_COLOR =
            new Color(245, 247, 250);

    private final Color TEXT_COLOR =
            new Color(30, 45, 65);

    private final Color BAR_COLOR =
            new Color(45, 105, 190);

    private final String[] months = {
            "Thg 1", "Thg 2", "Thg 3", "Thg 4",
            "Thg 5", "Thg 6", "Thg 7", "Thg 8",
            "Thg 9", "Thg 10", "Thg 11", "Thg 12"
    };

    private JComboBox<Integer> yearComboBox;
    private JLabel chartTitle;
    private JLabel totalLabel;
    private BarChart chart;

    private final long[] registrations = new long[12];

    public RegistrationChartPanel() {

        setLayout(new BorderLayout(0, 25));
        setBackground(BACKGROUND_COLOR);

        setBorder(
                BorderFactory.createEmptyBorder(30, 35, 30, 35)
        );

        add(createHeading(), BorderLayout.NORTH);

        JPanel chartContainer = new JPanel(
                new BorderLayout(0, 20)
        );

        chartContainer.setBackground(Color.WHITE);

        chartContainer.setBorder(
                BorderFactory.createCompoundBorder(
                        BorderFactory.createLineBorder(
                                new Color(225, 230, 238)
                        ),
                        BorderFactory.createEmptyBorder(
                                20, 20, 20, 20
                        )
                )
        );

        // Thanh chọn năm
        JPanel toolbar = new JPanel(
                new FlowLayout(FlowLayout.LEFT, 12, 5)
        );

        toolbar.setBackground(Color.WHITE);

        toolbar.add(new JLabel("Chọn năm:"));

        yearComboBox = new JComboBox<>();
        yearComboBox.setFont(
                new Font("Arial", Font.PLAIN, 13)
        );

        toolbar.add(yearComboBox);

        JButton refreshButton = new JButton("Làm mới");

        refreshButton.addActionListener(e -> loadChart());

        toolbar.add(refreshButton);

        chartContainer.add(toolbar, BorderLayout.NORTH);

        // Tiêu đề biểu đồ và tổng số
        JPanel infoPanel = new JPanel(
                new BorderLayout()
        );

        infoPanel.setBackground(Color.WHITE);

        chartTitle = new JLabel("Số lượt đăng ký mới theo tháng");

        chartTitle.setFont(
                new Font("Arial", Font.BOLD, 18)
        );

        chartTitle.setForeground(TEXT_COLOR);

        totalLabel = new JLabel("Tổng số: 0 người");

        totalLabel.setFont(
                new Font("Arial", Font.PLAIN, 13)
        );

        totalLabel.setForeground(Color.GRAY);

        infoPanel.add(chartTitle, BorderLayout.NORTH);
        infoPanel.add(totalLabel, BorderLayout.SOUTH);

        chartContainer.add(infoPanel, BorderLayout.CENTER);

        // Biểu đồ
        chart = new BarChart();

        // Sử dụng chart ở vùng trung tâm để biểu đồ có thể co giãn
        chartContainer.add(chart, BorderLayout.CENTER);

        add(chartContainer, BorderLayout.CENTER);

        loadAvailableYears();

        yearComboBox.addActionListener(e -> loadChart());

        if (yearComboBox.getItemCount() > 0) {
            loadChart();
        }
    }

    private JPanel createHeading() {

        JPanel panel = new JPanel();

        panel.setLayout(
                new BoxLayout(panel, BoxLayout.Y_AXIS)
        );

        panel.setBackground(BACKGROUND_COLOR);

        JLabel title = new JLabel("Thống kê đăng ký");

        title.setFont(
                new Font("Arial", Font.BOLD, 28)
        );

        title.setForeground(TEXT_COLOR);

        JLabel description = new JLabel(
                "Xem thống kê đăng ký người dùng theo tháng"
        );

        description.setFont(
                new Font("Arial", Font.PLAIN, 14)
        );

        description.setForeground(Color.GRAY);

        panel.add(title);
        panel.add(Box.createVerticalStrut(8));
        panel.add(description);

        return panel;
    }

    // Lấy danh sách năm có người dùng đăng ký
    private void loadAvailableYears() {

        String sql =
                "SELECT DISTINCT EXTRACT(YEAR FROM created_at)::int AS year " +
                "FROM users " +
                "WHERE deleted_at IS NULL " +
                "ORDER BY year DESC";

        List<Integer> years = new ArrayList<>();

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {

            while (rs.next()) {
                years.add(rs.getInt("year"));
            }

        } catch (SQLException e) {

            JOptionPane.showMessageDialog(
                    this,
                    "Không thể tải danh sách năm:\n" + e.getMessage(),
                    "Lỗi cơ sở dữ liệu",
                    JOptionPane.ERROR_MESSAGE
            );

            e.printStackTrace();
        }

        // Luôn bổ sung năm hiện tại để có thể xem dữ liệu 0
        int currentYear = Year.now().getValue();

        if (!years.contains(currentYear)) {
            years.add(currentYear);
        }

        Collections.sort(years, Collections.reverseOrder());

        yearComboBox.removeAllItems();

        for (Integer year : years) {
            yearComboBox.addItem(year);
        }
    }

    // Truy vấn dữ liệu đăng ký theo tháng
    private void loadChart() {

        Integer selectedYear =
                (Integer) yearComboBox.getSelectedItem();

        if (selectedYear == null) {
            return;
        }

        String sql =
                "SELECT month, new_user_count " +
                "FROM fn_new_users_by_month(?) " +
                "ORDER BY month";

        // Khởi tạo 12 tháng với giá trị mặc định bằng 0
        for (int i = 0; i < 12; i++) {
            registrations[i] = 0;
        }

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, selectedYear);

            try (ResultSet rs = ps.executeQuery()) {

                while (rs.next()) {

                    int month = rs.getInt("month");
                    long count = rs.getLong("new_user_count");

                    if (month >= 1 && month <= 12) {
                        registrations[month - 1] = count;
                    }
                }
            }

            chartTitle.setText(
                    "Số lượt đăng ký mới theo tháng - " + selectedYear
            );

            long total = 0;

            for (long count : registrations) {
                total += count;
            }

            totalLabel.setText(
                    "Tổng số: " + total + " người"
            );

            chart.repaint();

        } catch (SQLException e) {

            JOptionPane.showMessageDialog(
                    this,
                    "Không thể tải dữ liệu biểu đồ:\n" + e.getMessage(),
                    "Lỗi cơ sở dữ liệu",
                    JOptionPane.ERROR_MESSAGE
            );

            e.printStackTrace();
        }
    }

    // Biểu đồ cột tự vẽ bằng Java2D
    private class BarChart extends JPanel {

        public BarChart() {

            setBackground(Color.WHITE);

            setPreferredSize(
                    new Dimension(800, 450)
            );
        }

        @Override
        protected void paintComponent(Graphics g) {

            super.paintComponent(g);

            Graphics2D g2 = (Graphics2D) g.create();

            g2.setRenderingHint(
                    RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON
            );

            int width = getWidth();
            int height = getHeight();

            int left = 65;
            int right = 30;
            int top = 45;
            int bottom = 65;

            int chartWidth = width - left - right;
            int chartHeight = height - top - bottom;

            if (chartWidth <= 0 || chartHeight <= 0) {
                g2.dispose();
                return;
            }

            // Tìm giá trị lớn nhất
            long maxValue = 0;

            for (long value : registrations) {
                maxValue = Math.max(maxValue, value);
            }

            // Tính giới hạn trục Y tự động
            long maxAxis = calculateMaxAxis(maxValue);

            // Vẽ trục Y và đường lưới
            g2.setFont(
                    new Font("Arial", Font.PLAIN, 12)
            );

            for (int i = 0; i <= 5; i++) {

                long value = maxAxis * i / 5;

                int y = top + chartHeight
                        - (int) ((double) value / maxAxis * chartHeight);

                g2.setColor(new Color(225, 230, 238));

                g2.drawLine(
                        left, y,
                        width - right, y
                );

                g2.setColor(Color.GRAY);

                String label = String.valueOf(value);

                g2.drawString(
                        label,
                        left - 15 - g2.getFontMetrics().stringWidth(label),
                        y + 5
                );
            }

            // Vẽ các cột
            int spacing = chartWidth / 12;
            int barWidth = Math.max(8, spacing / 2);

            for (int i = 0; i < 12; i++) {

                long value = registrations[i];

                int barHeight = (int) (
                        (double) value / maxAxis * chartHeight
                );

                int x = left + spacing * i
                        + (spacing - barWidth) / 2;

                int y = top + chartHeight - barHeight;

                // Cột biểu đồ
                g2.setColor(BAR_COLOR);

                if (barHeight > 0) {
                    g2.fillRoundRect(
                            x, y,
                            barWidth, barHeight,
                            8, 8
                    );
                }

                // Số lượng phía trên cột
                g2.setColor(TEXT_COLOR);

                String valueText = String.valueOf(value);

                int textX = x + barWidth / 2
                        - g2.getFontMetrics().stringWidth(valueText) / 2;

                int textY = Math.max(top + 15, y - 8);

                g2.drawString(
                        valueText,
                        textX,
                        textY
                );

                // Nhãn tháng
                g2.setColor(Color.GRAY);

                String month = months[i];

                int monthX = x + barWidth / 2
                        - g2.getFontMetrics().stringWidth(month) / 2;

                g2.drawString(
                        month,
                        monthX,
                        height - 30
                );
            }

            // Tiêu đề trục Y
            g2.setColor(TEXT_COLOR);

            g2.drawString(
                    "Số lượng người dùng",
                    10, 20
            );

            // Tiêu đề trục X
            String xTitle = "Tháng";

            g2.drawString(
                    xTitle,
                    width / 2 - g2.getFontMetrics().stringWidth(xTitle) / 2,
                    height - 5
            );

            g2.dispose();
        }

        // Làm tròn giới hạn trục Y để biểu đồ dễ đọc
        private long calculateMaxAxis(long maxValue) {

            if (maxValue == 0) {
                return 5;
            }

            double rawStep = maxValue / 5.0;

            double magnitude =
                    Math.pow(10, Math.floor(Math.log10(rawStep)));

            double normalized = rawStep / magnitude;

            double niceStep;

            if (normalized <= 1) {
                niceStep = 1;
            } else if (normalized <= 2) {
                niceStep = 2;
            } else if (normalized <= 5) {
                niceStep = 5;
            } else {
                niceStep = 10;
            }

            long step = Math.max(
                    1,
                    (long) Math.ceil(niceStep * magnitude)
            );

            return step * 5;
        }
    }
}
