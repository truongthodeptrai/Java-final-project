
package admin;

import common.DBConnection;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.sql.*;
import java.text.SimpleDateFormat;
import java.text.ParseException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Calendar;
import java.util.Date;

public class NewUserPanel extends JPanel {

    private final Color BACKGROUND_COLOR =
            new Color(245, 247, 250);

    private final Color TEXT_COLOR =
            new Color(30, 45, 65);

    private JSpinner fromDate;
    private JSpinner toDate;
    private JTextField searchField;
    private JComboBox<String> sortFilter;
    private JTable table;
    private DefaultTableModel model;

    public NewUserPanel() {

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

        mainContent.add(createToolbar(), BorderLayout.NORTH);
        mainContent.add(createUserTable(), BorderLayout.CENTER);

        add(mainContent, BorderLayout.CENTER);

        loadUsers();
    }

    private JPanel createHeading() {

        JPanel panel = new JPanel();

        panel.setLayout(
                new BoxLayout(panel, BoxLayout.Y_AXIS)
        );

        panel.setBackground(BACKGROUND_COLOR);

        JLabel title = new JLabel("Đăng ký mới");

        title.setFont(
                new Font("Arial", Font.BOLD, 28)
        );

        title.setForeground(TEXT_COLOR);

        JLabel description = new JLabel(
                "Xem người dùng mới đăng ký trong khoảng thời gian đã chọn"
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
                        BorderFactory.createEmptyBorder(5, 10, 5, 10)
                )
        );

        fromDate = createDateSpinner(LocalDate.now().minusDays(30));
        toDate = createDateSpinner(LocalDate.now());

        searchField = new JTextField(15);

        searchField.setFont(
                new Font("Arial", Font.PLAIN, 13)
        );

        searchField.setToolTipText(
                "Tìm theo tên đăng nhập, họ và tên hoặc email"
        );

        sortFilter = new JComboBox<>(
                new String[]{
                        "Tên",
                        "Ngày đăng ký",
                        "Email"
                }
        );

        sortFilter.setFont(
                new Font("Arial", Font.PLAIN, 13)
        );

        JButton filterButton = new JButton("Lọc");
        JButton refreshButton = new JButton("Làm mới");

        filterButton.addActionListener(e -> loadUsers());
        refreshButton.addActionListener(e -> {
            searchField.setText("");
            loadUsers();
        });

        searchField.addActionListener(e -> loadUsers());
        sortFilter.addActionListener(e -> loadUsers());

        panel.add(new JLabel("Từ ngày:"));
        panel.add(fromDate);

        panel.add(new JLabel("Đến ngày:"));
        panel.add(toDate);

        panel.add(new JLabel("Tên / email:"));
        panel.add(searchField);

        panel.add(new JLabel("Sắp xếp theo:"));
        panel.add(sortFilter);

        panel.add(filterButton);
        panel.add(refreshButton);

        return panel;
    }

    private JSpinner createDateSpinner(LocalDate date) {

        JSpinner spinner = new JSpinner(
                new SpinnerDateModel(
                        Date.from(date.atStartOfDay(ZoneId.systemDefault()).toInstant()),
                        null,
                        null,
                        Calendar.DAY_OF_MONTH
                )
        );

        spinner.setEditor(
                new JSpinner.DateEditor(spinner, "dd/MM/yyyy")
        );

        return spinner;
    }

    private JPanel createUserTable() {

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

        JLabel title = new JLabel("Người dùng đã đăng ký");

        title.setFont(
                new Font("Arial", Font.BOLD, 18)
        );

        title.setForeground(TEXT_COLOR);

        panel.add(title, BorderLayout.NORTH);

        String[] columns = {
                "Tên đăng nhập",
                "Họ và tên",
                "Email",
                "Ngày đăng ký"
        };

        model = new DefaultTableModel(
                columns, 0
        ) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        table = AdminTableStyle.create(model,
                new int[]{120, 180, 280},                 // Tên đăng nhập
                new int[]{145, 220, Integer.MAX_VALUE},   // Họ và tên
                new int[]{170, 280, Integer.MAX_VALUE},   // Email
                new int[]{145, 170, 210});                // Ngày đăng ký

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

    private void loadUsers() {

        try {
            fromDate.commitEdit();
            toDate.commitEdit();
        } catch (ParseException ex) {
            JOptionPane.showMessageDialog(this, "Ngày không hợp lệ. Hãy nhập dd/MM/yyyy.",
                    "Khoảng thời gian không hợp lệ", JOptionPane.WARNING_MESSAGE);
            return;
        }

        ZoneId zone = ZoneId.systemDefault();
        LocalDate start = ((Date) fromDate.getValue()).toInstant().atZone(zone).toLocalDate();
        LocalDate end = ((Date) toDate.getValue()).toInstant().atZone(zone).toLocalDate();

        if (start.isAfter(end)) {

            JOptionPane.showMessageDialog(
                    this,
                    "Ngày bắt đầu không được lớn hơn ngày kết thúc.",
                    "Khoảng thời gian không hợp lệ",
                    JOptionPane.WARNING_MESSAGE
            );

            return;
        }

        String keyword = searchField.getText().trim();

        String sortOption =
                (String) sortFilter.getSelectedItem();

        String orderBy;

        if ("Tên".equals(sortOption)) {
            orderBy = "LOWER(full_name) ASC, username ASC";
        } else if ("Email".equals(sortOption)) {
            orderBy = "LOWER(email) ASC, user_id ASC";
        } else {
            orderBy = "created_at DESC, user_id DESC";
        }

        String sql =
                "SELECT user_id, username, full_name, email, created_at " +
                "FROM fn_new_users(?, ?) " +
                "WHERE (username ILIKE ? OR full_name ILIKE ? OR email ILIKE ?) " +
                "ORDER BY " + orderBy;

        model.setRowCount(0);

        SimpleDateFormat formatter =
                new SimpleDateFormat("dd/MM/yyyy HH:mm:ss");

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setTimestamp(
                    1,
                    Timestamp.from(start.atStartOfDay(zone).toInstant())
            );

            ps.setTimestamp(
                    2,
                    Timestamp.from(end.plusDays(1).atStartOfDay(zone).toInstant())
            );

            String searchPattern = "%" + keyword + "%";

            ps.setString(3, searchPattern);
            ps.setString(4, searchPattern);
            ps.setString(5, searchPattern);

            try (ResultSet rs = ps.executeQuery()) {

                while (rs.next()) {

                    String username = rs.getString("username");
                    String fullName = rs.getString("full_name");
                    String email = rs.getString("email");

                    Timestamp createdAt =
                            rs.getTimestamp("created_at");

                    model.addRow(
                            new Object[]{
                                    username,
                                    fullName,
                                    email,
                                    formatter.format(createdAt)
                            }
                    );
                }
            }

        } catch (SQLException e) {

            JOptionPane.showMessageDialog(
                    this,
                    "Không thể tải danh sách người dùng mới:\n"
                            + e.getMessage(),
                    "Lỗi cơ sở dữ liệu",
                    JOptionPane.ERROR_MESSAGE
            );

            e.printStackTrace();
        }
    }
}
