
package admin;

import common.DBConnection;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;

public class ActivityPanel extends JPanel {

    private final Color BACKGROUND_COLOR =
            new Color(245, 247, 250);

    private final Color TEXT_COLOR =
            new Color(30, 45, 65);

    private JSpinner fromDate;
    private JSpinner toDate;

    private JTextField searchField;
    private JComboBox<String> activityType;
    private JComboBox<String> comparison;
    private JTextField activityCount;
    private JComboBox<String> sort;

    private DefaultTableModel tableModel;

    private final List<ActivityUser> users = new ArrayList<>();

    public ActivityPanel() {
        setLayout(new BorderLayout(0, 25));
        setBackground(BACKGROUND_COLOR);

        setBorder(BorderFactory.createEmptyBorder(30, 35, 30, 35));

        add(createHeading(), BorderLayout.NORTH);

        JPanel content = new JPanel(new BorderLayout(0, 15));
        content.setBackground(BACKGROUND_COLOR);

        content.add(createToolbar(), BorderLayout.NORTH);
        content.add(createActivityTable(), BorderLayout.CENTER);

        add(content, BorderLayout.CENTER);

        updateFilterControls();
        loadActivities();
    }

    private JPanel createHeading() {

        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBackground(BACKGROUND_COLOR);

        JLabel title = new JLabel("Hoạt động người dùng");
        title.setFont(new Font("Arial", Font.BOLD, 28));
        title.setForeground(TEXT_COLOR);

        JLabel description = new JLabel(
                "Theo dõi hoạt động người dùng trong khoảng thời gian đã chọn"
        );
        description.setFont(new Font("Arial", Font.PLAIN, 14));
        description.setForeground(Color.GRAY);

        panel.add(title);
        panel.add(Box.createVerticalStrut(8));
        panel.add(description);

        return panel;
    }

    private JPanel createToolbar() {

        JPanel toolbar = new JPanel(new WrapToolbarLayout(10, 10));

        toolbar.setBackground(Color.WHITE);
        toolbar.setBorder(
                BorderFactory.createEmptyBorder(10, 10, 10, 10)
        );

        // Khoảng thời gian
        fromDate = createDateSpinner(LocalDate.now().minusDays(30));
        toDate = createDateSpinner(LocalDate.now());

        toolbar.add(new JLabel("Từ ngày:"));
        toolbar.add(fromDate);

        toolbar.add(new JLabel("Đến ngày:"));
        toolbar.add(toDate);

        // Tìm kiếm
        searchField = new JTextField(12);
        searchField.setToolTipText("Tìm username hoặc họ tên");

        toolbar.add(new JLabel("Tìm kiếm:"));
        toolbar.add(searchField);

        // Loại hoạt động
        activityType = new JComboBox<>(new String[]{
                "Không lọc",
                "Số lần mở ứng dụng",
                "Số người đã trò chuyện",
                "Số nhóm đã trò chuyện"
        });

        toolbar.add(new JLabel("Loại hoạt động:"));
        toolbar.add(activityType);

        // Toán tử
        comparison = new JComboBox<>(new String[]{
                "=", "<", ">"
        });

        activityCount = new JTextField(5);
        activityCount.setToolTipText("Nhập số lượng cần lọc");

        toolbar.add(comparison);
        toolbar.add(activityCount);

        // Sắp xếp
        sort = new JComboBox<>(new String[]{
                "Tên", "Ngày tạo"
        });

        toolbar.add(new JLabel("Sắp xếp theo:"));
        toolbar.add(sort);

        // Nút áp dụng
        JButton filterButton = new JButton("Áp dụng");
        filterButton.addActionListener(e -> loadActivities());

        JButton refreshButton = new JButton("Làm mới");
        refreshButton.addActionListener(e -> {
            searchField.setText("");
            activityType.setSelectedIndex(0);
            activityCount.setText("");
            comparison.setSelectedIndex(0);
            sort.setSelectedIndex(0);
            loadActivities();
        });

        toolbar.add(filterButton);
        toolbar.add(refreshButton);

        activityType.addActionListener(e -> updateFilterControls());

        searchField.addActionListener(e -> loadActivities());
        activityCount.addActionListener(e -> loadActivities());
        sort.addActionListener(e -> loadActivities());

        return toolbar;
    }

    private JSpinner createDateSpinner(LocalDate date) {

        Date initialDate = java.sql.Date.valueOf(date);

        JSpinner spinner = new JSpinner(
                new SpinnerDateModel(
                        initialDate,
                        null,
                        null,
                        java.util.Calendar.DAY_OF_MONTH
                )
        );

        spinner.setEditor(
                new JSpinner.DateEditor(spinner, "dd/MM/yyyy")
        );

        return spinner;
    }

    private void updateFilterControls() {

        boolean enabled = activityType.getSelectedIndex() != 0;

        comparison.setEnabled(enabled);
        activityCount.setEnabled(enabled);
    }

    private JScrollPane createActivityTable() {

        String[] columns = {
                "Tên đăng nhập",
                "Họ và tên",
                "Số lần mở ứng dụng",
                "Số người đã trò chuyện",
                "Số nhóm đã trò chuyện"
        };

        tableModel = new DefaultTableModel(
                new Object[0][columns.length], columns
        ) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        JTable table = AdminTableStyle.create(tableModel,
                new int[]{120, 170, 280},                 // Tên đăng nhập
                new int[]{145, 235, Integer.MAX_VALUE},   // Họ và tên
                new int[]{145, 165, 195},                 // Số lần mở ứng dụng
                new int[]{160, 180, 215},                 // Số người đã trò chuyện
                new int[]{160, 180, 215});                // Số nhóm đã trò chuyện

        table.setRowHeight(42);
        table.setFont(new Font("Arial", Font.PLAIN, 13));

        table.getTableHeader().setFont(
                new Font("Arial", Font.BOLD, 13)
        );

        table.getTableHeader().setBackground(
                new Color(235, 240, 247)
        );

        table.getTableHeader().setForeground(TEXT_COLOR);

        table.setSelectionBackground(
                new Color(220, 235, 250)
        );

        table.setShowVerticalLines(false);
        table.setFillsViewportHeight(true);

        JScrollPane scrollPane = new JScrollPane(table);

        scrollPane.setBorder(
                BorderFactory.createLineBorder(
                        new Color(225, 230, 238)
                )
        );

        return scrollPane;
    }

    private void loadActivities() {

        LocalDate from;
        LocalDate to;

        try {
            from = getSpinnerDate(fromDate);
            to = getSpinnerDate(toDate);
        } catch (Exception e) {
            showError("Ngày tháng không hợp lệ.");
            return;
        }

        if (from.isAfter(to)) {
            showError("Ngày bắt đầu không được lớn hơn ngày kết thúc.");
            return;
        }

        Integer filterValue = null;

        if (activityType.getSelectedIndex() != 0) {

            String value = activityCount.getText().trim();

            if (value.isEmpty()) {
                showError("Vui lòng nhập số lượng hoạt động cần lọc.");
                return;
            }

            try {
                filterValue = Integer.parseInt(value);

                if (filterValue < 0) {
                    showError("Số lượng hoạt động không được âm.");
                    return;
                }

            } catch (NumberFormatException e) {
                showError("Số lượng hoạt động phải là số nguyên không âm.");
                return;
            }
        }

        try {
            users.clear();

            LocalDateTime startDate = from.atStartOfDay();
            LocalDateTime endDate = to.plusDays(1).atStartOfDay();

            String sql =
                    "SELECT user_id, username, full_name, created_at, " +
                    "open_count, chat_people, chat_groups " +
                    "FROM fn_active_users(?, ?)";

            try (Connection conn = DBConnection.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {

                ps.setTimestamp(1, Timestamp.valueOf(startDate));
                ps.setTimestamp(2, Timestamp.valueOf(endDate));

                try (ResultSet rs = ps.executeQuery()) {

                    while (rs.next()) {

                        ActivityUser user = new ActivityUser(
                                rs.getLong("user_id"),
                                rs.getString("username"),
                                rs.getString("full_name"),
                                rs.getTimestamp("created_at"),
                                rs.getLong("open_count"),
                                rs.getLong("chat_people"),
                                rs.getLong("chat_groups")
                        );

                        users.add(user);
                    }
                }
            }

            applyFilters(filterValue);

        } catch (SQLException e) {
            e.printStackTrace();
            showError("Không thể tải dữ liệu hoạt động: " + e.getMessage());
        }
    }

    private void applyFilters(Integer filterValue) {

        String keyword = searchField.getText()
                .trim()
                .toLowerCase();

        List<ActivityUser> result = new ArrayList<>();

        for (ActivityUser user : users) {

            // Tìm kiếm username và họ tên
            boolean matchesSearch =
                    user.username.toLowerCase().contains(keyword)
                    || (user.fullName != null
                    && user.fullName.toLowerCase().contains(keyword));

            if (!matchesSearch) {
                continue;
            }

            // Lọc theo loại hoạt động được chọn
            if (filterValue != null) {

                long activityValue;

                switch (activityType.getSelectedIndex()) {
                    case 1:
                        activityValue = user.openCount;
                        break;

                    case 2:
                        activityValue = user.chatPeople;
                        break;

                    case 3:
                        activityValue = user.chatGroups;
                        break;

                    default:
                        continue;
                }

                String operator =
                        (String) comparison.getSelectedItem();

                boolean matches;

                switch (operator) {
                    case "=":
                        matches = activityValue == filterValue;
                        break;

                    case "<":
                        matches = activityValue < filterValue;
                        break;

                    case ">":
                        matches = activityValue > filterValue;
                        break;

                    default:
                        matches = true;
                }

                if (!matches) {
                    continue;
                }
            }

            result.add(user);
        }

        // Sắp xếp
        if (sort.getSelectedIndex() == 0) {

            result.sort(
                    Comparator.comparing(
                            (ActivityUser u) ->
                                    u.fullName == null ? "" : u.fullName,
                            String.CASE_INSENSITIVE_ORDER
                    ).thenComparing(
                            u -> u.username,
                            String.CASE_INSENSITIVE_ORDER
                    )
            );

        } else {

            result.sort(
                    Comparator.comparing(
                            (ActivityUser u) -> u.createdAt,
                            Comparator.nullsLast(Comparator.reverseOrder())
                    )
            );
        }

        // Hiển thị bảng
        tableModel.setRowCount(0);

        for (ActivityUser user : result) {

            tableModel.addRow(new Object[]{
                    user.username,
                    user.fullName,
                    user.openCount,
                    user.chatPeople,
                    user.chatGroups
            });
        }
    }

    private LocalDate getSpinnerDate(JSpinner spinner) {

        Date date = (Date) spinner.getValue();

        return new java.sql.Date(date.getTime())
                .toLocalDate();
    }

    private void showError(String message) {

        JOptionPane.showMessageDialog(
                this,
                message,
                "Thông báo",
                JOptionPane.WARNING_MESSAGE
        );
    }

    private static class ActivityUser {

        private final long userId;
        private final String username;
        private final String fullName;
        private final Timestamp createdAt;

        private final long openCount;
        private final long chatPeople;
        private final long chatGroups;

        private ActivityUser(
                long userId,
                String username,
                String fullName,
                Timestamp createdAt,
                long openCount,
                long chatPeople,
                long chatGroups
        ) {
            this.userId = userId;
            this.username = username;
            this.fullName = fullName;
            this.createdAt = createdAt;
            this.openCount = openCount;
            this.chatPeople = chatPeople;
            this.chatGroups = chatGroups;
        }
    }
}
