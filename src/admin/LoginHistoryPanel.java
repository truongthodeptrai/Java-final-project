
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
import java.time.format.DateTimeFormatter;

public class LoginHistoryPanel extends JPanel {

    private final Color BACKGROUND_COLOR =
            new Color(245, 247, 250);

    private final Color TEXT_COLOR =
            new Color(30, 45, 65);

    private final DefaultTableModel model;
    private final JTable table;

    private final DateTimeFormatter formatter =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");

    public LoginHistoryPanel() {

        setLayout(new BorderLayout(0, 25));
        setBackground(BACKGROUND_COLOR);

        setBorder(
                BorderFactory.createEmptyBorder(30, 35, 30, 35)
        );

        String[] columns = {
                "Thời gian đăng nhập",
                "Tên đăng nhập",
                "Họ và tên"
        };

        model = new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        table = AdminTableStyle.create(model,
                new int[]{160, 190, 230},                // Thời gian đăng nhập
                new int[]{125, 200, 340},                // Tên đăng nhập
                new int[]{145, 270, Integer.MAX_VALUE}); // Họ và tên

        styleTable();

        add(createHeading(), BorderLayout.NORTH);
        add(createLoginTable(), BorderLayout.CENTER);

        loadLoginHistory();
    }

    private JPanel createHeading() {

        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBackground(BACKGROUND_COLOR);

        JLabel title = new JLabel("Lịch sử đăng nhập");

        title.setFont(new Font("Arial", Font.BOLD, 28));
        title.setForeground(TEXT_COLOR);

        JLabel description = new JLabel(
                "Xem danh sách đăng nhập của toàn bộ người dùng"
        );

        description.setFont(new Font("Arial", Font.PLAIN, 14));
        description.setForeground(Color.GRAY);

        panel.add(title);
        panel.add(Box.createVerticalStrut(8));
        panel.add(description);

        return panel;
    }

    private JPanel createLoginTable() {

        JPanel panel = new JPanel(new BorderLayout(0, 15));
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

        JPanel topPanel = new JPanel(new BorderLayout());

        topPanel.setBackground(Color.WHITE);

        JLabel title = new JLabel("Danh sách đăng nhập");

        title.setFont(new Font("Arial", Font.BOLD, 18));
        title.setForeground(TEXT_COLOR);

        JButton refreshButton = new JButton("Làm mới");

        refreshButton.setFont(
                new Font("Arial", Font.BOLD, 12)
        );

        refreshButton.setFocusPainted(false);

        refreshButton.addActionListener(e -> loadLoginHistory());

        topPanel.add(title, BorderLayout.WEST);
        topPanel.add(refreshButton, BorderLayout.EAST);

        panel.add(topPanel, BorderLayout.NORTH);

        JScrollPane scrollPane = new JScrollPane(table);

        scrollPane.setBorder(BorderFactory.createEmptyBorder());

        panel.add(scrollPane, BorderLayout.CENTER);

        return panel;
    }

    private void styleTable() {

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
    }

    private void loadLoginHistory() {

        model.setRowCount(0);

        String sql =
                "SELECT logged_in_at, username, full_name " +
                "FROM v_login_list " +
                "ORDER BY logged_in_at DESC, id DESC";

        try (Connection conn = DBConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {

            while (rs.next()) {

                Timestamp timestamp =
                        rs.getTimestamp("logged_in_at");

                String loginTime = "";

                if (timestamp != null) {
                    loginTime = formatter.format(
                            timestamp.toLocalDateTime()
                    );
                }

                String username = rs.getString("username");
                String fullName = rs.getString("full_name");

                model.addRow(new Object[]{
                        loginTime,
                        username,
                        fullName
                });
            }

        } catch (SQLException ex) {

            JOptionPane.showMessageDialog(
                    this,
                    "Không thể tải lịch sử đăng nhập:\n"
                            + ex.getMessage(),
                    "Lỗi cơ sở dữ liệu",
                    JOptionPane.ERROR_MESSAGE
            );

            ex.printStackTrace();
        }
    }
}
