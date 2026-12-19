
package admin;

import common.DBConnection;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumn;
import java.awt.*;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;

public class GroupPanel extends JPanel {

    private final Color BACKGROUND_COLOR =
        new Color(245, 247, 250);

    private final Color TEXT_COLOR =
        new Color(30, 45, 65);

    private final JTextField searchField;
    private final JComboBox<String> sortFilter;
    private final JTable groupTable;
    private final DefaultTableModel tableModel;

    private static final DateTimeFormatter DATE_FORMAT =
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");

    public GroupPanel() {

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

        // Thanh công cụ
        JPanel toolbar = new JPanel(
            new FlowLayout(FlowLayout.LEFT, 12, 10)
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

        searchField = new JTextField(22);
        searchField.setFont(
            new Font("Arial", Font.PLAIN, 14)
        );
        searchField.setToolTipText("Nhập tên nhóm cần tìm");

        String[] sortOptions = {
            "ID tăng dần",
            "Tên",
            "Ngày tạo"
        };

        sortFilter = new JComboBox<>(sortOptions);

        sortFilter.setFont(
            new Font("Arial", Font.PLAIN, 13)
        );

        JButton refreshButton = new JButton("Làm mới");

        toolbar.add(searchField);
        toolbar.add(new JLabel("Sắp xếp theo:"));
        toolbar.add(sortFilter);
        toolbar.add(refreshButton);

        mainContent.add(toolbar, BorderLayout.NORTH);

        // Bảng nhóm
        String[] columns = {
            "ID",
            "Tên nhóm",
            "Ngày tạo",
            "Thành viên",
            "Quản trị viên"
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

        groupTable = createResponsiveTable(tableModel);

        groupTable.setRowHeight(40);
        groupTable.setFont(
            new Font("Arial", Font.PLAIN, 13)
        );

        groupTable.getTableHeader().setFont(
            new Font("Arial", Font.BOLD, 13)
        );

        groupTable.getTableHeader().setBackground(
            new Color(240, 243, 248)
        );

        groupTable.setSelectionBackground(
            new Color(225, 235, 250)
        );

        groupTable.setShowVerticalLines(false);
        groupTable.setFillsViewportHeight(true);

        configureGroupTableColumns(groupTable);

        JScrollPane scrollPane = new JScrollPane(groupTable);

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

        JLabel tableTitle = new JLabel("Danh sách nhóm");

        tableTitle.setFont(
            new Font("Arial", Font.BOLD, 18)
        );

        tableTitle.setForeground(TEXT_COLOR);

        tablePanel.add(tableTitle, BorderLayout.NORTH);
        tablePanel.add(scrollPane, BorderLayout.CENTER);

        // Các nút xem thành viên và admin
        JPanel actionPanel = new JPanel(
            new FlowLayout(FlowLayout.RIGHT, 10, 5)
        );

        actionPanel.setBackground(Color.WHITE);

        JButton membersButton =
            new JButton("Xem thành viên");

        JButton adminsButton =
            new JButton("Xem quản trị viên");

        actionPanel.add(membersButton);
        actionPanel.add(adminsButton);

        tablePanel.add(actionPanel, BorderLayout.SOUTH);

        mainContent.add(tablePanel, BorderLayout.CENTER);

        add(mainContent, BorderLayout.CENTER);

        // Sự kiện tìm kiếm
        searchField.getDocument().addDocumentListener(
            new DocumentListener() {

                @Override
                public void insertUpdate(DocumentEvent e) {
                    loadGroups();
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    loadGroups();
                }

                @Override
                public void changedUpdate(DocumentEvent e) {
                    loadGroups();
                }
            }
        );

        // Sự kiện sắp xếp
        sortFilter.addActionListener(e -> loadGroups());

        // Làm mới danh sách
        refreshButton.addActionListener(e -> loadGroups());

        // Xem thành viên
        membersButton.addActionListener(
            e -> showSelectedGroupMembers()
        );

        // Xem admin
        adminsButton.addActionListener(
            e -> showSelectedGroupAdmins()
        );

        // Nhấn đúp vào nhóm để xem thành viên
        groupTable.addMouseListener(
            new java.awt.event.MouseAdapter() {
                @Override
                public void mouseClicked(
                    java.awt.event.MouseEvent e
                ) {
                    if (e.getClickCount() == 2) {
                        showSelectedGroupMembers();
                    }
                }
            }
        );

        // Tải dữ liệu ban đầu
        loadGroups();
    }

    private JPanel createHeading() {

        JPanel panel = new JPanel();

        panel.setLayout(
            new BoxLayout(panel, BoxLayout.Y_AXIS)
        );

        panel.setBackground(BACKGROUND_COLOR);

        JLabel title = new JLabel("Nhóm trò chuyện");

        title.setFont(
            new Font("Arial", Font.BOLD, 28)
        );

        title.setForeground(TEXT_COLOR);

        JLabel description = new JLabel(
            "Quản lý nhóm trò chuyện và thành viên"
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

    private static JTable createResponsiveTable(DefaultTableModel model) {
        return new JTable(model) {
            @Override
            public boolean getScrollableTracksViewportWidth() {
                if (getParent() instanceof JViewport viewport) {
                    int minimumWidth = 0;
                    for (int i = 0; i < getColumnCount(); i++) {
                        minimumWidth += getColumnModel().getColumn(i).getMinWidth();
                    }
                    return getAutoResizeMode() != AUTO_RESIZE_OFF
                            && viewport.getExtentSize().width >= minimumWidth;
                }
                return super.getScrollableTracksViewportWidth();
            }

            @Override
            public String getToolTipText(java.awt.event.MouseEvent event) {
                int row = rowAtPoint(event.getPoint());
                int column = columnAtPoint(event.getPoint());
                if (row < 0 || column < 0) return null;
                Object value = getValueAt(row, column);
                return value == null ? null : value.toString();
            }
        };
    }

    private static void configureGroupTableColumns(JTable table) {
        // Tên nhóm dài được ưu tiên; các cột ID và số lượng giữ gọn.
        table.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
        setColumnWidths(table, 0, 52, 64, 76);                     // ID
        setColumnWidths(table, 1, 150, 330, Integer.MAX_VALUE);    // Tên nhóm
        setColumnWidths(table, 2, 150, 180, 210);                  // Ngày tạo
        setColumnWidths(table, 3, 84, 100, 136);                    // Thành viên
        setColumnWidths(table, 4, 100, 120, 150);                   // Quản trị viên

        DefaultTableCellRenderer leftRenderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(
                    JTable table, Object value, boolean isSelected,
                    boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(
                        table, value, isSelected, hasFocus, row, column);
                setHorizontalAlignment(SwingConstants.LEFT);
                setBorder(BorderFactory.createCompoundBorder(
                        getBorder(), BorderFactory.createEmptyBorder(0, 8, 0, 8)));
                return this;
            }
        };
        for (int i = 0; i < table.getColumnCount(); i++) {
            table.getColumnModel().getColumn(i).setCellRenderer(leftRenderer);
        }
    }

    private static void setColumnWidths(
            JTable table, int index, int min, int preferred, int max) {
        TableColumn column = table.getColumnModel().getColumn(index);
        column.setMinWidth(min);
        column.setMaxWidth(max);
        column.setPreferredWidth(preferred);
        column.setWidth(preferred);
    }

    // Đọc danh sách nhóm từ view v_chat_group_summary
    private void loadGroups() {

        String keyword = searchField.getText().trim();

        String orderBy = groupOrderBy(sortFilter.getSelectedItem());

        String sql =
            "SELECT id, name, created_at, member_count, " +
            "admin_count " +
            "FROM v_chat_group_summary " +
            "WHERE name ILIKE ? " +
            "ORDER BY " + orderBy;

        tableModel.setRowCount(0);

        try (
            Connection conn = DBConnection.getConnection();
            PreparedStatement ps = conn.prepareStatement(sql)
        ) {

            ps.setString(1, "%" + keyword + "%");

            try (ResultSet rs = ps.executeQuery()) {

                while (rs.next()) {

                    long id = rs.getLong("id");
                    String name = rs.getString("name");

                    Timestamp createdAt =
                        rs.getTimestamp("created_at");

                    String formattedDate = createdAt == null
                        ? ""
                        : createdAt.toLocalDateTime()
                            .format(DATE_FORMAT);

                    long memberCount =
                        rs.getLong("member_count");

                    long adminCount =
                        rs.getLong("admin_count");

                    tableModel.addRow(new Object[] {
                        id,
                        name,
                        formattedDate,
                        memberCount,
                        adminCount
                    });
                }
            }

        } catch (SQLException e) {

            JOptionPane.showMessageDialog(
                this,
                "Không thể tải danh sách nhóm:\n" + e.getMessage(),
                "Lỗi cơ sở dữ liệu",
                JOptionPane.ERROR_MESSAGE
            );
        }
    }

    private static String groupOrderBy(Object selectedSort) {
        if ("Ngày tạo".equals(selectedSort)) {
            return "created_at DESC, id DESC";
        }
        if ("Tên".equals(selectedSort)) {
            return "lower(name) ASC, id ASC";
        }
        // Mặc định sắp xếp ID nhóm tăng dần.
        return "id ASC";
    }

    // Lấy ID nhóm đang được chọn
    private Long getSelectedGroupId() {

        int selectedRow = groupTable.getSelectedRow();

        if (selectedRow == -1) {

            JOptionPane.showMessageDialog(
                this,
                "Vui lòng chọn một nhóm trước.",
                "Thông báo",
                JOptionPane.INFORMATION_MESSAGE
            );

            return null;
        }

        int modelRow =
            groupTable.convertRowIndexToModel(selectedRow);

        return ((Number) tableModel.getValueAt(
            modelRow, 0
        )).longValue();
    }

    // Lấy tên nhóm đang được chọn
    private String getSelectedGroupName() {

        int selectedRow = groupTable.getSelectedRow();

        if (selectedRow == -1) {
            return "";
        }

        int modelRow =
            groupTable.convertRowIndexToModel(selectedRow);

        return String.valueOf(
            tableModel.getValueAt(modelRow, 1)
        );
    }

    // Hiển thị danh sách thành viên của nhóm
    private void showSelectedGroupMembers() {

        Long groupId = getSelectedGroupId();

        if (groupId == null) {
            return;
        }

        showGroupUsers(groupId, false);
    }

    // Hiển thị danh sách admin của nhóm
    private void showSelectedGroupAdmins() {

        Long groupId = getSelectedGroupId();

        if (groupId == null) {
            return;
        }

        showGroupUsers(groupId, true);
    }

    // Truy vấn thành viên hoặc admin theo nhóm
    private void showGroupUsers(
        long groupId,
        boolean adminsOnly
    ) {

        String groupName = getSelectedGroupName();

        String title = adminsOnly
            ? "Danh sách quản trị viên"
            : "Danh sách thành viên";

        String sql =
            "SELECT u.username, u.full_name, gm.role, gm.joined_at " +
            "FROM group_members gm " +
            "JOIN users u ON u.id = gm.user_id " +
            "WHERE gm.group_id = ? " +
            "AND u.deleted_at IS NULL " +
            (adminsOnly ? "AND gm.role = 'admin' " : "") +
            "ORDER BY gm.role DESC, u.username ASC";

        String[] columns = {
            "Tên đăng nhập",
            "Họ và tên",
            "Vai trò",
            "Ngày tham gia"
        };

        DefaultTableModel model = new DefaultTableModel(
            columns, 0
        ) {
            @Override
            public boolean isCellEditable(
                int row, int column
            ) {
                return false;
            }
        };

        try (
            Connection conn = DBConnection.getConnection();
            PreparedStatement ps = conn.prepareStatement(sql)
        ) {

            ps.setLong(1, groupId);

            try (ResultSet rs = ps.executeQuery()) {

                while (rs.next()) {

                    Timestamp joinedAt =
                        rs.getTimestamp("joined_at");

                    String formattedDate = joinedAt == null
                        ? ""
                        : joinedAt.toLocalDateTime()
                            .format(DATE_FORMAT);

                    model.addRow(new Object[] {
                        rs.getString("username"),
                        rs.getString("full_name"),
                        "admin".equals(rs.getString("role"))
                            ? "Quản trị viên"
                            : "Thành viên",
                        formattedDate
                    });
                }
            }

            JTable userTable = AdminTableStyle.create(model,
                    new int[]{110, 150, 240},                 // Tên đăng nhập
                    new int[]{125, 200, Integer.MAX_VALUE},   // Họ và tên
                    new int[]{110, 125, 150},                 // Vai trò
                    new int[]{150, 180, 210});                // Ngày tham gia

            userTable.setRowHeight(35);

            userTable.setFont(
                new Font("Arial", Font.PLAIN, 13)
            );

            userTable.getTableHeader().setFont(
                new Font("Arial", Font.BOLD, 13)
            );

            userTable.setFillsViewportHeight(true);

            JScrollPane scrollPane =
                new JScrollPane(userTable);

            scrollPane.setPreferredSize(
                new Dimension(650, 250)
            );

            JOptionPane.showMessageDialog(
                this,
                scrollPane,
                title + " - " + groupName,
                JOptionPane.INFORMATION_MESSAGE
            );

        } catch (SQLException e) {

            JOptionPane.showMessageDialog(
                this,
                "Không thể tải danh sách thành viên:\n"
                    + e.getMessage(),
                "Lỗi cơ sở dữ liệu",
                JOptionPane.ERROR_MESSAGE
            );
        }
    }
}
