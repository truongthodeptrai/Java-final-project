
package admin;

import common.DBConnection;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;

public class SpamReportPanel extends JPanel {

    private final Color BACKGROUND_COLOR =
        new Color(245, 247, 250);

    private final Color TEXT_COLOR =
        new Color(30, 45, 65);

    private final Color BLUE_COLOR =
        new Color(45, 105, 190);

    private final JTextField searchField;
    private final JComboBox<String> dateFilter;
    private final JComboBox<String> sortFilter;

    private final JTable reportTable;
    private final DefaultTableModel tableModel;

    private static final DateTimeFormatter DATE_FORMAT =
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");

    public SpamReportPanel() {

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

        // Toolbar
        JPanel toolbar = new JPanel(
            new WrapToolbarLayout(12, 10)
        );

        toolbar.setBackground(Color.WHITE);

        toolbar.setBorder(
            BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(
                    new Color(225, 230, 238)
                ),
                BorderFactory.createEmptyBorder(5, 10, 5, 10)
            )
        );

        searchField = new JTextField(18);
        searchField.setFont(
            new Font("Arial", Font.PLAIN, 13)
        );
        searchField.setToolTipText(
            "Tìm tên đăng nhập hoặc email của người bị báo cáo hoặc người báo cáo"
        );

        String[] dateOptions = {
            "Tất cả thời gian",
            "Hôm nay",
            "7 ngày qua",
            "30 ngày qua"
        };

        dateFilter = new JComboBox<>(dateOptions);

        dateFilter.setFont(
            new Font("Arial", Font.PLAIN, 13)
        );

        String[] sortOptions = {
            "Thời gian báo cáo",
            "Tên đăng nhập"
        };

        sortFilter = new JComboBox<>(sortOptions);

        sortFilter.setFont(
            new Font("Arial", Font.PLAIN, 13)
        );

        JButton refreshButton = new JButton("Làm mới");

        JButton lockButton = new JButton(
            "Khóa tài khoản được chọn"
        );

        lockButton.setFont(
            new Font("Arial", Font.BOLD, 13)
        );

        lockButton.setForeground(Color.WHITE);
        lockButton.setBackground(BLUE_COLOR);
        lockButton.setFocusPainted(false);
        lockButton.setBorderPainted(false);

        toolbar.add(new JLabel("Tên đăng nhập / email:"));
        toolbar.add(searchField);
        toolbar.add(new JLabel("Ngày báo cáo:"));
        toolbar.add(dateFilter);
        toolbar.add(new JLabel("Sắp xếp theo:"));
        toolbar.add(sortFilter);
        toolbar.add(refreshButton);
        toolbar.add(lockButton);

        mainContent.add(toolbar, BorderLayout.NORTH);

        // Bảng báo cáo
        String[] columns = {
            "ID",
            "User ID",
            "Người dùng bị báo cáo",
            "Người báo cáo",
            "Lý do",
            "Thời gian báo cáo",
            "Trạng thái",
            "Email người bị báo cáo",
            "Email người báo cáo"
        };

        tableModel = new DefaultTableModel(
            columns, 0
        ) {
            @Override
            public boolean isCellEditable(
                int row, int column
            ) {
                return false;
            }
        };

        reportTable = new JTable(tableModel) {
            @Override
            public String getToolTipText(java.awt.event.MouseEvent event) {
                int row = rowAtPoint(event.getPoint());
                int column = columnAtPoint(event.getPoint());
                if (row < 0 || column < 0) return null;
                Object value = getValueAt(row, column);
                return value == null ? null : value.toString();
            }
        };
        reportTable.setRowHeight(40);

        reportTable.setFont(
            new Font("Arial", Font.PLAIN, 13)
        );

        reportTable.getTableHeader().setFont(
            new Font("Arial", Font.BOLD, 13)
        );

        reportTable.getTableHeader().setBackground(
            new Color(240, 243, 248)
        );

        reportTable.setSelectionBackground(
            new Color(225, 235, 250)
        );

        reportTable.setShowVerticalLines(false);
        reportTable.setFillsViewportHeight(true);

        // Ẩn hai cột ID nội bộ
        reportTable.removeColumn(
            reportTable.getColumnModel().getColumn(0)
        );

        reportTable.removeColumn(
            reportTable.getColumnModel().getColumn(0)
        );

        // Email dài hơn tên tài khoản; cho phép cuộn ngang tại màn hình nhỏ.
        int[] widths = {165, 145, 180, 150, 100, 195, 195};
        reportTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        for (int i = 0; i < widths.length; i++) {
            reportTable.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }

        JScrollPane scrollPane =
            new JScrollPane(reportTable);

        scrollPane.setBorder(
            BorderFactory.createEmptyBorder()
        );

        JPanel tablePanel = new JPanel(
            new BorderLayout(0, 15)
        );

        tablePanel.setBackground(Color.WHITE);

        tablePanel.setBorder(
            BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(
                    new Color(225, 230, 238)
                ),
                BorderFactory.createEmptyBorder(
                    20, 20, 20, 20
                )
            )
        );

        JLabel tableTitle = new JLabel(
            "Danh sách báo cáo spam"
        );

        tableTitle.setFont(
            new Font("Arial", Font.BOLD, 18)
        );

        tableTitle.setForeground(TEXT_COLOR);

        tablePanel.add(tableTitle, BorderLayout.NORTH);
        tablePanel.add(scrollPane, BorderLayout.CENTER);

        mainContent.add(tablePanel, BorderLayout.CENTER);

        add(mainContent, BorderLayout.CENTER);

        // Sự kiện tìm kiếm
        searchField.getDocument().addDocumentListener(
            new DocumentListener() {

                @Override
                public void insertUpdate(DocumentEvent e) {
                    loadReports();
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    loadReports();
                }

                @Override
                public void changedUpdate(DocumentEvent e) {
                    loadReports();
                }
            }
        );

        // Sự kiện lọc thời gian
        dateFilter.addActionListener(e -> loadReports());

        // Sự kiện sắp xếp
        sortFilter.addActionListener(e -> loadReports());

        // Làm mới
        refreshButton.addActionListener(e -> loadReports());

        // Khóa tài khoản
        lockButton.addActionListener(
            e -> lockSelectedReportedUser()
        );

        // Tải dữ liệu ban đầu
        loadReports();
    }

    private JPanel createHeading() {

        JPanel panel = new JPanel();

        panel.setLayout(
            new BoxLayout(panel, BoxLayout.Y_AXIS)
        );

        panel.setBackground(BACKGROUND_COLOR);

        JLabel title = new JLabel("Báo cáo spam");

        title.setFont(
            new Font("Arial", Font.BOLD, 28)
        );

        title.setForeground(TEXT_COLOR);

        JLabel description = new JLabel(
            "Xem xét báo cáo spam và quản lý tài khoản bị báo cáo"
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

    // Tải báo cáo từ v_spam_report_list
    private void loadReports() {

        String keyword = searchField.getText().trim();

        String dateCondition = "";

        String selectedDate =
            (String) dateFilter.getSelectedItem();

        if ("Hôm nay".equals(selectedDate)) {
            dateCondition =
                " AND v.created_at >= CURRENT_DATE";
        } else if ("7 ngày qua".equals(selectedDate)) {
            dateCondition =
                " AND v.created_at >= NOW() - INTERVAL '7 days'";
        } else if ("30 ngày qua".equals(selectedDate)) {
            dateCondition =
                " AND v.created_at >= NOW() - INTERVAL '30 days'";
        }

        String orderBy;

        if ("Tên đăng nhập".equals(sortFilter.getSelectedItem())) {
            orderBy =
                "lower(v.reported_username) ASC, v.created_at DESC, v.id DESC";
        } else {
            orderBy =
                "v.created_at DESC, v.id DESC";
        }

        String sql =
            "SELECT v.id, v.created_at, v.reason, v.status, " +
            "v.reported_user_id, v.reported_username, v.reporter_username, " +
            "ru.email AS reported_email, rp.email AS reporter_email " +
            "FROM v_spam_report_list v " +
            "JOIN spam_reports sr ON sr.id = v.id " +
            "JOIN users ru ON ru.id = v.reported_user_id " +
            "JOIN users rp ON rp.id = sr.reporter_id " +
            "WHERE (v.reported_username ILIKE ? OR v.reporter_username ILIKE ? " +
            "OR ru.email ILIKE ? OR rp.email ILIKE ?) " +
            dateCondition +
            " ORDER BY " + orderBy;

        tableModel.setRowCount(0);

        try (
            Connection conn = DBConnection.getConnection();
            PreparedStatement ps = conn.prepareStatement(sql)
        ) {

            ps.setString(1, "%" + keyword + "%");
            ps.setString(2, "%" + keyword + "%");
            ps.setString(3, "%" + keyword + "%");
            ps.setString(4, "%" + keyword + "%");

            try (ResultSet rs = ps.executeQuery()) {

                while (rs.next()) {

                    long reportId = rs.getLong("id");

                    long reportedUserId =
                        rs.getLong("reported_user_id");

                    Timestamp createdAt =
                        rs.getTimestamp("created_at");

                    String formattedDate = createdAt == null
                        ? ""
                        : createdAt.toLocalDateTime()
                            .format(DATE_FORMAT);

                    String status =
                        formatStatus(rs.getString("status"));

                    tableModel.addRow(new Object[] {
                        reportId,
                        reportedUserId,
                        rs.getString("reported_username"),
                        rs.getString("reporter_username"),
                        rs.getString("reason"),
                        formattedDate,
                        status,
                        rs.getString("reported_email"),
                        rs.getString("reporter_email")
                    });
                }
            }

        } catch (SQLException e) {

            JOptionPane.showMessageDialog(
                this,
                "Không thể tải danh sách báo cáo:\n"
                    + e.getMessage(),
                "Lỗi cơ sở dữ liệu",
                JOptionPane.ERROR_MESSAGE
            );
        }
    }

    private String formatStatus(String status) {

        if ("pending".equals(status)) {
            return "Chờ xử lý";
        }

        if ("resolved".equals(status)) {
            return "Đã xử lý";
        }

        if ("dismissed".equals(status)) {
            return "Đã bỏ qua";
        }

        return status;
    }

    // Khóa tài khoản và cập nhật báo cáo trong cùng transaction
    private void lockSelectedReportedUser() {

        int selectedRow = reportTable.getSelectedRow();

        if (selectedRow == -1) {

            JOptionPane.showMessageDialog(
                this,
                "Vui lòng chọn một báo cáo trước.",
                "Thông báo",
                JOptionPane.INFORMATION_MESSAGE
            );

            return;
        }

        int modelRow =
            reportTable.convertRowIndexToModel(selectedRow);

        long reportId =
            ((Number) tableModel.getValueAt(
                modelRow, 0
            )).longValue();

        long reportedUserId =
            ((Number) tableModel.getValueAt(
                modelRow, 1
            )).longValue();

        String username =
            String.valueOf(
                tableModel.getValueAt(modelRow, 2)
            );

        String status =
            String.valueOf(
                tableModel.getValueAt(modelRow, 6)
            );

        if (!"Chờ xử lý".equals(status)) {

            JOptionPane.showMessageDialog(
                this,
                "Báo cáo này đã được xử lý hoặc đã bị bỏ qua.",
                "Không thể xử lý",
                JOptionPane.WARNING_MESSAGE
            );

            return;
        }

        int confirmation = JOptionPane.showConfirmDialog(
            this,
            "Bạn có chắc chắn muốn khóa tài khoản "
                + username + "?\n\n"
                + "Báo cáo sẽ được chuyển sang trạng thái resolved.",
            "Xác nhận khóa tài khoản",
            JOptionPane.YES_NO_OPTION,
            JOptionPane.WARNING_MESSAGE
        );

        if (confirmation != JOptionPane.YES_OPTION) {
            return;
        }

        try {
            processLockAndResolve(reportId, reportedUserId);

            JOptionPane.showMessageDialog(
                this,
                "Đã khóa tài khoản " + username
                    + " và cập nhật báo cáo thành công.",
                "Thành công",
                JOptionPane.INFORMATION_MESSAGE
            );

            loadReports();

        } catch (SQLException e) {

            JOptionPane.showMessageDialog(
                this,
                "Không thể xử lý báo cáo:\n" + e.getMessage(),
                "Lỗi",
                JOptionPane.ERROR_MESSAGE
            );
        }
    }

    // Thực hiện hai thao tác trong một transaction
    private void processLockAndResolve(
        long reportId,
        long reportedUserId
    ) throws SQLException {

        String checkReportSql =
            "SELECT reported_user_id, status " +
            "FROM spam_reports " +
            "WHERE id = ? " +
            "FOR UPDATE";

        String lockUserSql =
            "UPDATE users " +
            "SET status = 'locked', locked_at = now() " +
            "WHERE id = ? AND deleted_at IS NULL";

        String resolveReportSql =
            "UPDATE spam_reports " +
            "SET status = 'resolved', handled_at = now() " +
            "WHERE id = ? AND status = 'pending'";

        try (Connection conn = DBConnection.getConnection()) {

            conn.setAutoCommit(false);

            try {

                // Kiểm tra và khóa bản ghi báo cáo
                try (PreparedStatement ps =
                         conn.prepareStatement(checkReportSql)) {

                    ps.setLong(1, reportId);

                    try (ResultSet rs = ps.executeQuery()) {

                        if (!rs.next()) {
                            throw new SQLException(
                                "Không tìm thấy báo cáo."
                            );
                        }

                        long actualUserId =
                            rs.getLong("reported_user_id");

                        String reportStatus =
                            rs.getString("status");

                        if (actualUserId != reportedUserId) {
                            throw new SQLException(
                                "Thông tin tài khoản trong báo cáo không hợp lệ."
                            );
                        }

                        if (!"pending".equals(reportStatus)) {
                            throw new SQLException(
                                "Báo cáo không còn ở trạng thái pending."
                            );
                        }
                    }
                }

                // Khóa tài khoản bị báo cáo
                try (PreparedStatement ps =
                         conn.prepareStatement(lockUserSql)) {

                    ps.setLong(1, reportedUserId);

                    if (ps.executeUpdate() != 1) {
                        throw new SQLException(
                            "Không thể khóa tài khoản. "
                                + "Tài khoản có thể đã bị xóa."
                        );
                    }
                }

                // Đánh dấu báo cáo đã xử lý
                try (PreparedStatement ps =
                         conn.prepareStatement(resolveReportSql)) {

                    ps.setLong(1, reportId);

                    if (ps.executeUpdate() != 1) {
                        throw new SQLException(
                            "Không thể cập nhật trạng thái báo cáo."
                        );
                    }
                }

                conn.commit();

            } catch (SQLException | RuntimeException e) {

                try {
                    conn.rollback();
                } catch (SQLException rollbackError) {
                    e.addSuppressed(rollbackError);
                }

                throw e;

            } finally {
                try {
                    conn.setAutoCommit(true);
                } catch (SQLException ignored) {
                    // Kết nối sẽ được đóng bởi try-with-resources
                }
            }
        }
    }
}
