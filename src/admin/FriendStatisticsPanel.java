package admin;

import common.DBConnection;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public class FriendStatisticsPanel extends JPanel {

    private final Color BACKGROUND_COLOR =
            new Color(245, 247, 250);

    private final Color TEXT_COLOR =
            new Color(30, 45, 65);

    private JTextField searchField;
    private JTextField friendCountField;

    private JComboBox<String> conditionFilter;
    private JComboBox<String> sortFilter;

    private JTable table;
    private DefaultTableModel model;

    public FriendStatisticsPanel() {

        setLayout(new BorderLayout(0, 25));
        setBackground(BACKGROUND_COLOR);

        setBorder(
                BorderFactory.createEmptyBorder(30, 35, 30, 35)
        );

        add(createHeading(), BorderLayout.NORTH);

        JPanel mainContent = new JPanel(
                new BorderLayout(0, 20)
        );

        mainContent.setBackground(BACKGROUND_COLOR);

        mainContent.add(
                createToolbar(),
                BorderLayout.NORTH
        );

        mainContent.add(
                createFriendTable(),
                BorderLayout.CENTER
        );

        add(mainContent, BorderLayout.CENTER);

        loadFriendStatistics();
    }

    // Tiêu đề trang
    private JPanel createHeading() {

        JPanel panel = new JPanel();

        panel.setLayout(
                new BoxLayout(panel, BoxLayout.Y_AXIS)
        );

        panel.setBackground(BACKGROUND_COLOR);

        JLabel title = new JLabel("Thống kê bạn bè");

        title.setFont(
                new Font("Arial", Font.BOLD, 28)
        );

        title.setForeground(TEXT_COLOR);

        JLabel description = new JLabel(
                "Xem người dùng và thống kê quan hệ bạn bè"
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

    // Thanh tìm kiếm, lọc và sắp xếp
    private JPanel createToolbar() {

        JPanel panel = new JPanel(
                new WrapToolbarLayout(12, 10)
        );

        panel.setBackground(Color.WHITE);

        panel.setBorder(
                BorderFactory.createCompoundBorder(
                        BorderFactory.createLineBorder(
                                new Color(225, 230, 238)
                        ),
                        BorderFactory.createEmptyBorder(
                                5, 10, 5, 10
                        )
                )
        );

        // Tìm kiếm
        searchField = new JTextField(15);

        searchField.setFont(
                new Font("Arial", Font.PLAIN, 13)
        );

        searchField.setToolTipText(
                "Tìm theo tên đăng nhập hoặc họ tên"
        );

        // Điều kiện lọc số lượng bạn bè
        String[] conditions = {
                "=", "<", ">"
        };

        conditionFilter = new JComboBox<>(conditions);

        // Nhập số lượng bạn bè
        friendCountField = new JTextField(5);

        friendCountField.setToolTipText(
                "Nhập số lượng bạn bè trực tiếp"
        );

        // Sắp xếp
        String[] sortOptions = {
                "Tên",
                "Ngày tạo"
        };

        sortFilter = new JComboBox<>(sortOptions);

        // Nút lọc
        JButton filterButton = new JButton("Lọc");

        filterButton.addActionListener(
                e -> loadFriendStatistics()
        );

        // Nút làm mới
        JButton refreshButton = new JButton("Làm mới");

        refreshButton.addActionListener(e -> {

            searchField.setText("");
            friendCountField.setText("");

            conditionFilter.setSelectedIndex(0);
            sortFilter.setSelectedIndex(0);

            loadFriendStatistics();
        });

        // Enter trong ô tìm kiếm
        searchField.addActionListener(
                e -> loadFriendStatistics()
        );

        // Enter trong ô số lượng
        friendCountField.addActionListener(
                e -> loadFriendStatistics()
        );

        // Đổi điều kiện hoặc cách sắp xếp
        conditionFilter.addActionListener(
                e -> loadFriendStatistics()
        );

        sortFilter.addActionListener(
                e -> loadFriendStatistics()
        );

        panel.add(searchField);

        panel.add(new JLabel("Bạn bè trực tiếp:"));

        panel.add(conditionFilter);

        panel.add(friendCountField);

        panel.add(new JLabel("Sắp xếp theo:"));

        panel.add(sortFilter);

        panel.add(filterButton);

        panel.add(refreshButton);

        return panel;
    }

    // Bảng thống kê
    private JPanel createFriendTable() {

        JPanel panel = new JPanel(
                new BorderLayout(0, 15)
        );

        panel.setBackground(Color.WHITE);

        panel.setBorder(
                BorderFactory.createCompoundBorder(
                        BorderFactory.createLineBorder(
                                new Color(225, 230, 238)
                        ),
                        BorderFactory.createEmptyBorder(
                                20, 20, 20, 20
                        )
                )
        );

        JLabel title = new JLabel(
                "Thống kê quan hệ bạn bè"
        );

        title.setFont(
                new Font("Arial", Font.BOLD, 18)
        );

        title.setForeground(TEXT_COLOR);

        panel.add(title, BorderLayout.NORTH);

        String[] columns = {
                "Tên đăng nhập",
                "Họ và tên",
                "Bạn bè trực tiếp",
                "Bạn của bạn bè"
        };

        model = new DefaultTableModel(
                columns, 0
        ) {
            @Override
            public boolean isCellEditable(
                    int row, int column
            ) {
                return false;
            }
        };

        table = AdminTableStyle.create(model,
                new int[]{125, 185, 340},                 // Tên đăng nhập
                new int[]{145, 245, Integer.MAX_VALUE},   // Họ và tên
                new int[]{120, 145, 180},                 // Bạn bè trực tiếp
                new int[]{120, 145, 180});                // Bạn của bạn bè

        table.setRowHeight(40);

        table.setFont(
                new Font("Arial", Font.PLAIN, 13)
        );

        table.getTableHeader().setFont(
                new Font("Arial", Font.BOLD, 13)
        );

        table.getTableHeader().setBackground(
                new Color(240, 243, 248)
        );

        table.setSelectionBackground(
                new Color(225, 235, 250)
        );

        table.setShowVerticalLines(false);

        table.setFillsViewportHeight(true);

        JScrollPane scrollPane = new JScrollPane(table);

        scrollPane.setBorder(
                BorderFactory.createEmptyBorder()
        );

        panel.add(scrollPane, BorderLayout.CENTER);

        return panel;
    }

    // Tải dữ liệu từ PostgreSQL
    private void loadFriendStatistics() {

        String keyword = searchField.getText().trim();

        String countText = friendCountField.getText().trim();

        String condition =
                (String) conditionFilter.getSelectedItem();

        String sortOption =
                (String) sortFilter.getSelectedItem();

        // Kiểm tra số lượng bạn bè
        Integer friendCount = null;

        if (!countText.isEmpty()) {

            try {

                friendCount = Integer.parseInt(countText);

                if (friendCount < 0) {
                    throw new NumberFormatException();
                }

            } catch (NumberFormatException e) {

                JOptionPane.showMessageDialog(
                        this,
                        "Vui lòng nhập số nguyên không âm.",
                        "Giá trị không hợp lệ",
                        JOptionPane.WARNING_MESSAGE
                );

                return;
            }
        }

        // Chọn cách sắp xếp
        String orderBy;

        if ("Tên".equals(sortOption)) {
            orderBy =
                    "LOWER(full_name) ASC, username ASC";
        } else {
            orderBy =
                    "created_at DESC, user_id DESC";
        }

        StringBuilder sql = new StringBuilder(
                "SELECT username, full_name, " +
                "direct_friend_count, extended_friend_count " +
                "FROM v_user_friend_counts " +
                "WHERE (username ILIKE ? OR full_name ILIKE ?) "
        );

        // Thêm điều kiện lọc số lượng bạn trực tiếp
        if (friendCount != null) {

            sql.append(
                    "AND direct_friend_count "
                            + condition + " ? "
            );
        }

        sql.append("ORDER BY ").append(orderBy);

        model.setRowCount(0);

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps =
                     conn.prepareStatement(sql.toString())) {

            String searchPattern = "%" + keyword + "%";

            ps.setString(1, searchPattern);
            ps.setString(2, searchPattern);

            if (friendCount != null) {
                ps.setInt(3, friendCount);
            }

            try (ResultSet rs = ps.executeQuery()) {

                while (rs.next()) {

                    model.addRow(
                            new Object[]{
                                    rs.getString("username"),
                                    rs.getString("full_name"),
                                    rs.getLong("direct_friend_count"),
                                    rs.getLong("extended_friend_count")
                            }
                    );
                }
            }

        } catch (SQLException e) {

            JOptionPane.showMessageDialog(
                    this,
                    "Không thể tải thống kê bạn bè:\n"
                            + e.getMessage(),
                    "Lỗi cơ sở dữ liệu",
                    JOptionPane.ERROR_MESSAGE
            );

            e.printStackTrace();
        }
    }
}
