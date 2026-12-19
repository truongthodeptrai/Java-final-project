package admin;

import admin.dao.UserDAO;
import admin.dao.UserDAO.SortBy;
import admin.dao.UserDAO.User;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumn;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.Instant;
import java.time.ZoneId;
import java.text.Collator;
import java.util.Locale;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;

import jakarta.mail.MessagingException;

public class UserPanel extends JPanel {

    private final Color BACKGROUND_COLOR = new Color(245, 247, 250);
    private final Color TEXT_COLOR = new Color(30, 45, 65);
    private final Color BLUE_COLOR = new Color(45, 105, 190);

    private final UserDAO userDAO = new UserDAO();

    private JTextField searchField;
    private JComboBox<String> statusFilter;
    private DefaultTableModel tableModel;
    private JTable userTable;

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter CREATED_AT_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault());

    public UserPanel() {
        setLayout(new BorderLayout(0, 25));
        setBackground(BACKGROUND_COLOR);
        setBorder(BorderFactory.createEmptyBorder(30, 35, 30, 35));

        add(createHeading(), BorderLayout.NORTH);

        JPanel mainContent = new JPanel(new BorderLayout(0, 20));
        mainContent.setBackground(BACKGROUND_COLOR);
        mainContent.add(createToolbar(), BorderLayout.NORTH);
        mainContent.add(createUserTable(), BorderLayout.CENTER);

        add(mainContent, BorderLayout.CENTER);

        loadUsers();
    }

    private JPanel createHeading() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBackground(BACKGROUND_COLOR);

        JLabel title = new JLabel("Quản lý người dùng");
        title.setFont(new Font("Arial", Font.BOLD, 28));
        title.setForeground(TEXT_COLOR);

        JLabel description = new JLabel(
                "Quản lý tài khoản và thông tin cá nhân của người dùng"
        );
        description.setFont(new Font("Arial", Font.PLAIN, 14));
        description.setForeground(Color.GRAY);

        panel.add(title);
        panel.add(Box.createVerticalStrut(8));
        panel.add(description);

        return panel;
    }

    private JPanel createToolbar() {
        JPanel panel = new JPanel(new WrapToolbarLayout());
        panel.setBackground(Color.WHITE);
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(225, 230, 238)),
                BorderFactory.createEmptyBorder(5, 10, 5, 10)
        ));

        searchField = new JTextField(22);
        searchField.setFont(new Font("Arial", Font.PLAIN, 14));
        searchField.setToolTipText("Tìm theo tên đăng nhập hoặc họ tên");

        statusFilter = new JComboBox<>(new String[]{
                "Tất cả trạng thái",
                "Đang hoạt động",
                "Đã khóa"
        });
        statusFilter.setFont(new Font("Arial", Font.PLAIN, 13));

        JButton refreshButton = new JButton("Làm mới");
        styleSecondaryButton(refreshButton);
        refreshButton.addActionListener(e -> loadUsers());

        JButton addButton = new JButton("+ Thêm người dùng");
        addButton.setFont(new Font("Arial", Font.BOLD, 13));
        addButton.setForeground(Color.WHITE);
        addButton.setBackground(BLUE_COLOR);
        addButton.setFocusPainted(false);
        addButton.setBorderPainted(false);
        addButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        addButton.addActionListener(e -> showAddUserDialog());

        JButton editButton = new JButton("Chỉnh sửa");
        styleSecondaryButton(editButton);
        editButton.addActionListener(e -> showEditUserDialog());

        JButton passwordButton = new JButton("Cập nhật mật khẩu");
        styleSecondaryButton(passwordButton);
        passwordButton.addActionListener(e -> showUpdatePasswordDialog());

        JButton resetPasswordButton = new JButton("Khởi tạo lại mật khẩu");
        styleSecondaryButton(resetPasswordButton);
        resetPasswordButton.setToolTipText("Sinh mật khẩu ngẫu nhiên và gửi vào email của người dùng");
        resetPasswordButton.addActionListener(e -> showResetPasswordDialog());

        JButton lockButton = new JButton("Khóa / Mở khóa");
        styleSecondaryButton(lockButton);
        lockButton.addActionListener(e -> toggleSelectedUserLock());

        JButton deleteButton = new JButton("Xóa người dùng");
        styleSecondaryButton(deleteButton);
        deleteButton.setForeground(new Color(180, 45, 45));
        deleteButton.addActionListener(e -> deleteSelectedUser());

        JButton historyButton = new JButton("Lịch sử đăng nhập");
        styleSecondaryButton(historyButton);
        historyButton.setToolTipText("Xem lịch sử đăng nhập của tài khoản đang chọn");
        historyButton.addActionListener(e -> showSelectedUserLoginHistory());

        JButton friendsButton = new JButton("Danh sách bạn bè");
        styleSecondaryButton(friendsButton);
        friendsButton.setToolTipText("Xem bạn bè của tài khoản đang chọn");
        friendsButton.addActionListener(e -> showSelectedUserFriends());

        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                loadUsers();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                loadUsers();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                loadUsers();
            }
        });

        statusFilter.addActionListener(e -> loadUsers());

        panel.add(searchField);
        panel.add(statusFilter);
        panel.add(refreshButton);
        panel.add(addButton);
        panel.add(editButton);
        panel.add(deleteButton);
        panel.add(lockButton);
        panel.add(passwordButton);
        panel.add(resetPasswordButton);
        panel.add(historyButton);
        panel.add(friendsButton);

        return panel;
    }

    private void styleSecondaryButton(JButton button) {
        button.setFont(new Font("Arial", Font.BOLD, 13));
        button.setForeground(TEXT_COLOR);
        button.setBackground(new Color(235, 240, 247));
        button.setFocusPainted(false);
        button.setBorderPainted(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    private JPanel createUserTable() {
        JPanel panel = new JPanel(new BorderLayout(0, 15));
        panel.setBackground(Color.WHITE);
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(225, 230, 238)),
                BorderFactory.createEmptyBorder(20, 20, 20, 20)
        ));

        JLabel title = new JLabel("Tài khoản người dùng");
        title.setFont(new Font("Arial", Font.BOLD, 18));
        title.setForeground(TEXT_COLOR);
        JPanel tableHeading = new JPanel(new BorderLayout(0, 5));
        tableHeading.setOpaque(false);
        tableHeading.add(title, BorderLayout.NORTH);
        JLabel sortHint = new JLabel("Bấm ID, Họ và tên hoặc Ngày tạo để sắp xếp.");
        sortHint.setFont(new Font("Arial", Font.PLAIN, 12));
        sortHint.setForeground(Color.GRAY);
        tableHeading.add(sortHint, BorderLayout.SOUTH);
        panel.add(tableHeading, BorderLayout.NORTH);

        String[] columns = {
                "ID",
                "Tên đăng nhập",
                "Họ và tên",
                "Địa chỉ",
                "Email",
                "Giới tính",
                "Ngày sinh",
                "Trạng thái",
                "Ngày tạo"
        };

        tableModel = new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }

            @Override
            public Class<?> getColumnClass(int columnIndex) {
                return switch (columnIndex) {
                    case 0 -> Long.class;
                    case 8 -> Instant.class;
                    default -> String.class;
                };
            }
        };

        userTable = new JTable(tableModel) {
            @Override
            public boolean getScrollableTracksViewportWidth() {
                // Không ép các cột nhỏ hơn độ rộng tối thiểu khi cửa sổ hẹp.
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
        };
        userTable.setFillsViewportHeight(true);
        userTable.setRowHeight(40);
        userTable.setFont(new Font("Arial", Font.PLAIN, 13));
        userTable.getTableHeader().setFont(new Font("Arial", Font.BOLD, 13));
        userTable.getTableHeader().setBackground(new Color(240, 243, 248));
        userTable.setSelectionBackground(new Color(225, 235, 250));
        userTable.setShowVerticalLines(false);
        userTable.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
        configureUserTableColumns();

        TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(tableModel);
        Collator nameCollator = Collator.getInstance(Locale.forLanguageTag("vi-VN"));
        sorter.setComparator(2, (Object a, Object b) -> {
            int byGivenName = nameCollator.compare(givenName((String) a), givenName((String) b));
            return byGivenName != 0 ? byGivenName : nameCollator.compare((String) a, (String) b);
        });
        userTable.setRowSorter(sorter);
        // Mặc định hiển thị ID tăng dần; vẫn có thể bấm tiêu đề để đổi cách sắp xếp.
        userTable.getRowSorter().setSortKeys(
                List.of(new RowSorter.SortKey(0, SortOrder.ASCENDING))
        );

        JScrollPane scrollPane = new JScrollPane(userTable);
        scrollPane.setBorder(BorderFactory.createEmptyBorder());

        panel.add(scrollPane, BorderLayout.CENTER);
        return panel;
    }

    // Độ rộng ưu tiên theo nội dung; các cột văn bản dài có thể giãn theo cửa sổ.
    private void configureUserTableColumns() {
        setColumnWidths(0, 52, 64, 76);                    // ID
        setColumnWidths(1, 110, 165, 250);                 // Tên đăng nhập
        setColumnWidths(2, 132, 220, Integer.MAX_VALUE);   // Họ và tên
        setColumnWidths(3, 100, 220, Integer.MAX_VALUE);   // Địa chỉ
        setColumnWidths(4, 150, 255, Integer.MAX_VALUE);   // Email
        setColumnWidths(5, 64, 85, 100);                   // Giới tính
        setColumnWidths(6, 96, 112, 132);                  // Ngày sinh
        setColumnWidths(7, 120, 140, 180);                 // Trạng thái
        setColumnWidths(8, 132, 160, 190);                 // Ngày tạo

        // Giữ ID ở kiểu Long để sort theo số, chỉ đổi cách hiển thị sang căn trái.
        DefaultTableCellRenderer leftRenderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(
                    JTable table, Object value, boolean isSelected,
                    boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(
                        table, value, isSelected, hasFocus, row, column);
                setHorizontalAlignment(SwingConstants.LEFT);
                if (value instanceof Instant instant) {
                    setText(CREATED_AT_FORMAT.format(instant));
                }
                setBorder(BorderFactory.createCompoundBorder(
                        getBorder(), BorderFactory.createEmptyBorder(0, 9, 0, 9)));
                return this;
            }
        };
        userTable.setDefaultRenderer(Long.class, leftRenderer);
        userTable.setDefaultRenderer(String.class, leftRenderer);
        userTable.setDefaultRenderer(Instant.class, leftRenderer);
    }

    // Tên gọi tiếng Việt là từ cuối của họ tên, giống cách sắp xếp trong UserDAO.
    private static String givenName(String fullName) {
        String normalized = fullName.trim();
        return normalized.substring(normalized.lastIndexOf(' ') + 1);
    }

    private void setColumnWidths(int index, int min, int preferred, int max) {
        TableColumn column = userTable.getColumnModel().getColumn(index);
        column.setMinWidth(min);
        column.setMaxWidth(max);
        column.setPreferredWidth(preferred);
        column.setWidth(preferred);
    }

    /**
     * Hiển thị form và tạo tài khoản mới trong PostgreSQL.
     */
    private void showAddUserDialog() {
        JTextField usernameField = new JTextField(20);
        JPasswordField passwordField = new JPasswordField(20);
        JTextField fullNameField = new JTextField(20);
        JTextField addressField = new JTextField(20);
        JTextField emailField = new JTextField(20);
        JComboBox<String> genderField = new JComboBox<>(new String[]{
                "Chưa chọn", "Nam", "Nữ", "Khác"
        });
        JTextField dateOfBirthField = new JTextField(20);
        dateOfBirthField.setToolTipText("Định dạng dd/MM/yyyy, có thể để trống");

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 6, 6, 6);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        addFormRow(form, gbc, 0, "Tên đăng nhập *", usernameField);
        addFormRow(form, gbc, 1, "Mật khẩu *", passwordField);
        addFormRow(form, gbc, 2, "Họ và tên *", fullNameField);
        addFormRow(form, gbc, 3, "Địa chỉ", addressField);
        addFormRow(form, gbc, 4, "Email *", emailField);
        addFormRow(form, gbc, 5, "Giới tính", genderField);
        addFormRow(form, gbc, 6, "Ngày sinh", dateOfBirthField);

        int result = JOptionPane.showConfirmDialog(
                this,
                form,
                "Thêm người dùng mới",
                JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE
        );

        if (result != JOptionPane.OK_OPTION) {
            return;
        }

        String username = usernameField.getText().trim();
        String password = new String(passwordField.getPassword());
        String fullName = fullNameField.getText().trim();
        String address = addressField.getText().trim();
        String email = emailField.getText().trim();

        if (username.isEmpty() || password.isEmpty()
                || fullName.isEmpty() || email.isEmpty()) {
            JOptionPane.showMessageDialog(
                    this,
                    "Vui lòng nhập đầy đủ các trường bắt buộc (*).",
                    "Thiếu thông tin",
                    JOptionPane.WARNING_MESSAGE
            );
            return;
        }

        LocalDate dateOfBirth = null;
        String dateText = dateOfBirthField.getText().trim();
        if (!dateText.isEmpty()) {
            try {
                dateOfBirth = LocalDate.parse(dateText, DATE_FORMAT);
            } catch (DateTimeParseException ex) {
                JOptionPane.showMessageDialog(
                        this,
                        "Ngày sinh không hợp lệ. Vui lòng nhập theo định dạng dd/MM/yyyy.",
                        "Ngày sinh không hợp lệ",
                        JOptionPane.WARNING_MESSAGE
                );
                return;
            }
        }

        String gender;
        switch (genderField.getSelectedIndex()) {
            case 1:
                gender = "male";
                break;
            case 2:
                gender = "female";
                break;
            case 3:
                gender = "other";
                break;
            default:
                gender = null;
        }

        try {
            userDAO.createUser(
                    username,
                    password,
                    fullName,
                    address,
                    dateOfBirth,
                    gender,
                    email
            );

            JOptionPane.showMessageDialog(
                    this,
                    "Đã thêm người dùng thành công!",
                    "Thành công",
                    JOptionPane.INFORMATION_MESSAGE
            );

            loadUsers();
        } catch (SQLException | IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(
                    this,
                    "Không thể thêm người dùng.\n\nChi tiết: " + ex.getMessage(),
                    "Lỗi thêm người dùng",
                    JOptionPane.ERROR_MESSAGE
            );
        }
    }

    /**
     * Chỉnh sửa thông tin cá nhân của tài khoản đang được chọn.
     */
    private void showEditUserDialog() {
        int viewRow = userTable.getSelectedRow();
        if (viewRow < 0) {
            JOptionPane.showMessageDialog(this,
                    "Vui lòng chọn một người dùng trong bảng trước.",
                    "Chưa chọn người dùng", JOptionPane.WARNING_MESSAGE);
            return;
        }

        int modelRow = userTable.convertRowIndexToModel(viewRow);
        long userId = ((Number) tableModel.getValueAt(modelRow, 0)).longValue();

        try {
            java.util.Optional<User> found = userDAO.findById(userId);
            if (found.isEmpty()) {
                JOptionPane.showMessageDialog(this,
                        "Không tìm thấy người dùng. Danh sách sẽ được tải lại.",
                        "Không tìm thấy", JOptionPane.WARNING_MESSAGE);
                loadUsers();
                return;
            }

            User user = found.get();
            JTextField usernameField = new JTextField(user.getUsername(), 20);
            usernameField.setEditable(false);
            usernameField.setBackground(new Color(240, 243, 248));
            JTextField fullNameField = new JTextField(user.getFullName(), 20);
            JTextField addressField = new JTextField(nullToEmpty(user.getAddress()), 20);
            JTextField emailField = new JTextField(user.getEmail(), 20);
            JComboBox<String> genderField = new JComboBox<>(
                    new String[]{"Chưa chọn", "Nam", "Nữ", "Khác"});
            if ("male".equalsIgnoreCase(user.getGender())) genderField.setSelectedIndex(1);
            else if ("female".equalsIgnoreCase(user.getGender())) genderField.setSelectedIndex(2);
            else if ("other".equalsIgnoreCase(user.getGender())) genderField.setSelectedIndex(3);

            JTextField dobField = new JTextField(
                    user.getDateOfBirth() == null ? "" : user.getDateOfBirth().format(DATE_FORMAT), 20);
            dobField.setToolTipText("Định dạng dd/MM/yyyy, có thể để trống");

            JPanel form = new JPanel(new GridBagLayout());
            form.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
            GridBagConstraints gbc = new GridBagConstraints();
            gbc.insets = new Insets(6, 6, 6, 6);
            gbc.anchor = GridBagConstraints.WEST;
            gbc.fill = GridBagConstraints.HORIZONTAL;

            addFormRow(form, gbc, 0, "Tên đăng nhập", usernameField);
            addFormRow(form, gbc, 1, "Họ và tên *", fullNameField);
            addFormRow(form, gbc, 2, "Địa chỉ", addressField);
            addFormRow(form, gbc, 3, "Email *", emailField);
            addFormRow(form, gbc, 4, "Giới tính", genderField);
            addFormRow(form, gbc, 5, "Ngày sinh", dobField);

            int choice = JOptionPane.showConfirmDialog(this, form,
                    "Chỉnh sửa người dùng", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE);
            if (choice != JOptionPane.OK_OPTION) return;

            String fullName = fullNameField.getText().trim();
            String address = addressField.getText().trim();
            String email = emailField.getText().trim();
            if (fullName.isEmpty() || email.isEmpty()) {
                JOptionPane.showMessageDialog(this,
                        "Họ và tên và email không được để trống.",
                        "Thiếu thông tin", JOptionPane.WARNING_MESSAGE);
                return;
            }

            LocalDate dob = null;
            String dobText = dobField.getText().trim();
            if (!dobText.isEmpty()) {
                try {
                    dob = LocalDate.parse(dobText, DATE_FORMAT);
                } catch (DateTimeParseException ex) {
                    JOptionPane.showMessageDialog(this,
                            "Ngày sinh không hợp lệ. Dùng định dạng dd/MM/yyyy.",
                            "Ngày sinh không hợp lệ", JOptionPane.WARNING_MESSAGE);
                    return;
                }
            }

            String gender = null;
            if (genderField.getSelectedIndex() == 1) gender = "male";
            else if (genderField.getSelectedIndex() == 2) gender = "female";
            else if (genderField.getSelectedIndex() == 3) gender = "other";

            boolean updated = userDAO.updateUser(
                    userId, fullName, address, dob, gender, email);
            JOptionPane.showMessageDialog(this,
                    updated ? "Đã cập nhật thông tin người dùng thành công!"
                            : "Không có tài khoản nào được cập nhật.",
                    updated ? "Thành công" : "Không thể cập nhật",
                    updated ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
            loadUsers();

        } catch (SQLException | IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(this,
                    "Không thể chỉnh sửa người dùng.\n\nChi tiết: " + ex.getMessage(),
                    "Lỗi cập nhật", JOptionPane.ERROR_MESSAGE);
        }
    }

    private Long getSelectedUserId() {
        int viewRow = userTable.getSelectedRow();
        if (viewRow < 0) {
            JOptionPane.showMessageDialog(
                    this, "Vui lòng chọn một người dùng trong bảng trước.",
                    "Chưa chọn người dùng", JOptionPane.WARNING_MESSAGE
            );
            return null;
        }
        int modelRow = userTable.convertRowIndexToModel(viewRow);
        return ((Number) tableModel.getValueAt(modelRow, 0)).longValue();
    }

    // Admin không biết mật khẩu cũ, nên không thể re-encrypt PrivateKey hiện có.
    private static final String E2EE_PASSWORD_WARNING =
            "Nếu tài khoản dùng E2EE, đặt lại mật khẩu có thể làm mất khả năng đọc "
            + "tin nhắn nhóm cũ đã mã hóa bằng khóa cũ.";

    private void showUpdatePasswordDialog() {
        Long userId = getSelectedUserId();
        if (userId == null) return;
        int modelRow = userTable.convertRowIndexToModel(userTable.getSelectedRow());
        String username = String.valueOf(tableModel.getValueAt(modelRow, 1));

        JPasswordField newPasswordField = new JPasswordField(22);
        JPasswordField confirmPasswordField = new JPasswordField(22);
        JPanel fields = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 6, 6, 6);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        addFormRow(fields, gbc, 0, "Mật khẩu mới", newPasswordField);
        addFormRow(fields, gbc, 1, "Nhập lại mật khẩu", confirmPasswordField);

        JPanel form = new JPanel(new BorderLayout(0, 10));
        form.add(new JLabel("Tài khoản: " + username + " (ID " + userId + ")"),
                BorderLayout.NORTH);
        form.add(fields, BorderLayout.CENTER);
        JTextArea warning = new JTextArea(
                "Mật khẩu mới ít nhất 8 ký tự. Mật khẩu cũ sẽ không còn hợp lệ.\n"
                        + E2EE_PASSWORD_WARNING);
        warning.setEditable(false);
        warning.setLineWrap(true);
        warning.setWrapStyleWord(true);
        warning.setOpaque(false);
        warning.setColumns(36);
        warning.setRows(5);
        warning.setForeground(new Color(160, 85, 40));
        form.add(warning, BorderLayout.SOUTH);

        while (true) {
            int result = JOptionPane.showConfirmDialog(this, form,
                    "Cập nhật mật khẩu", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.WARNING_MESSAGE);
            char[] password = newPasswordField.getPassword();
            char[] confirmation = confirmPasswordField.getPassword();
            newPasswordField.setText("");
            confirmPasswordField.setText("");
            String newPassword = null;
            try {
                if (result != JOptionPane.OK_OPTION) return;
                if (password.length < 8 || new String(password).isBlank()) {
                    JOptionPane.showMessageDialog(this,
                            "Mật khẩu mới phải có ít nhất 8 ký tự và không được để trống.",
                            "Mật khẩu không hợp lệ", JOptionPane.WARNING_MESSAGE);
                    continue;
                }
                if (!Arrays.equals(password, confirmation)) {
                    JOptionPane.showMessageDialog(this,
                            "Hai mật khẩu không khớp.", "Xác nhận mật khẩu",
                            JOptionPane.WARNING_MESSAGE);
                    continue;
                }
                newPassword = new String(password);
            } finally {
                Arrays.fill(password, '\0');
                Arrays.fill(confirmation, '\0');
            }

            String passwordToSave = newPassword;
            runPasswordOperation("Đang cập nhật mật khẩu...", () -> {
                if (!userDAO.updatePassword(userId, passwordToSave)) {
                    throw new IllegalArgumentException(
                            "Tài khoản không tồn tại hoặc đã bị xóa.");
                }
                return "Đã cập nhật mật khẩu cho @" + username + ".";
            });
            return;
        }
    }

    private void showResetPasswordDialog() {
        Long userId = getSelectedUserId();
        if (userId == null) return;
        int modelRow = userTable.convertRowIndexToModel(userTable.getSelectedRow());
        String username = String.valueOf(tableModel.getValueAt(modelRow, 1));
        String email = String.valueOf(tableModel.getValueAt(modelRow, 4)).trim();
        if (email.isBlank()) {
            JOptionPane.showMessageDialog(this,
                    "Tài khoản chưa có email nhận mật khẩu mới.",
                    "Thiếu email", JOptionPane.WARNING_MESSAGE);
            return;
        }

        int result = JOptionPane.showConfirmDialog(this,
                "Khởi tạo lại mật khẩu cho @" + username + " (ID " + userId + ")?\n\n"
                        + "Một mật khẩu ngẫu nhiên mới sẽ được gửi đến: " + email + "\n"
                        + "Mật khẩu cũ sẽ không còn hợp lệ.\n\n"
                        + E2EE_PASSWORD_WARNING,
                "Xác nhận khởi tạo lại mật khẩu", JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE);
        if (result != JOptionPane.YES_OPTION) return;

        runPasswordOperation("Đang khởi tạo mật khẩu và gửi email...", () -> {
            String recipient = userDAO.resetPasswordAndSendEmail(userId, email);
            return "Đã khởi tạo mật khẩu và gửi yêu cầu chuyển thư đến: " + recipient
                    + "\nVui lòng kiểm tra hộp thư đến hoặc Spam.";
        });
    }

    // Hộp thoại modal tránh thao tác lặp trong lúc SwingWorker chạy JDBC/SMTP,
    // nhưng không thực thi kết nối trên EDT.
    private void runPasswordOperation(String progressText, Callable<String> operation) {
        JDialog progress = new JDialog(SwingUtilities.getWindowAncestor(this),
                "Đang xử lý", Dialog.ModalityType.APPLICATION_MODAL);
        progress.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        JPanel body = new JPanel(new BorderLayout(0, 12));
        body.setBorder(BorderFactory.createEmptyBorder(22, 24, 22, 24));
        body.add(new JLabel(progressText), BorderLayout.NORTH);
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        body.add(bar, BorderLayout.CENTER);
        progress.setContentPane(body);
        progress.pack();
        progress.setLocationRelativeTo(this);

        SwingWorker<String, Void> worker = new SwingWorker<>() {
            @Override
            protected String doInBackground() throws Exception {
                return operation.call();
            }

            @Override
            protected void done() {
                progress.dispose();
                try {
                    JOptionPane.showMessageDialog(UserPanel.this,
                            get(), "Thành công", JOptionPane.INFORMATION_MESSAGE);
                    loadUsers();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    JOptionPane.showMessageDialog(UserPanel.this,
                            "Không xác nhận được kết quả. Kiểm tra database trước khi thử lại.",
                            "Lỗi xử lý", JOptionPane.ERROR_MESSAGE);
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    String error = cause instanceof MessagingException
                            ? "Không gửi được email. Thao tác đổi mật khẩu đã được rollback. "
                                + "Kiểm tra địa chỉ email và cấu hình SMTP."
                            : cause.getMessage();
                    JOptionPane.showMessageDialog(UserPanel.this,
                            "Không thể hoàn tất thao tác.\n\n" + error,
                            "Lỗi mật khẩu", JOptionPane.ERROR_MESSAGE);
                }
            }
        };
        worker.execute();
        progress.setVisible(true);
    }

    private void showSelectedUserLoginHistory() {
        Long userId = getSelectedUserId();
        if (userId == null) return;

        try {
            List<UserDAO.LoginHistory> records = userDAO.findLoginHistory(userId);
            String[] columns = {"Thời gian", "Kết quả", "Lý do thất bại", "Địa chỉ IP", "Thiết bị / Trình duyệt"};
            DefaultTableModel model = new DefaultTableModel(columns, 0) {
                @Override public boolean isCellEditable(int row, int column) { return false; }
            };

            DateTimeFormatter timestampFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")
                    .withZone(java.time.ZoneId.systemDefault());

            for (UserDAO.LoginHistory item : records) {
                model.addRow(new Object[]{
                        item.getLoggedInAt() == null ? "" : timestampFormat.format(item.getLoggedInAt()),
                        item.isSuccess() ? "Thành công" : "Thất bại",
                        item.getFailureReason() == null ? "" : item.getFailureReason(),
                        item.getIpAddress() == null ? "" : item.getIpAddress(),
                        item.getUserAgent() == null ? "" : item.getUserAgent()
                });
            }

            JTable table = createDialogTable(model,
                    new int[]{150, 170, 210},                 // Thời gian
                    new int[]{90, 100, 125},                  // Kết quả
                    new int[]{130, 180, Integer.MAX_VALUE},   // Lý do thất bại
                    new int[]{105, 140, 190},                 // Địa chỉ IP
                    new int[]{130, 260, Integer.MAX_VALUE});  // Thiết bị / Trình duyệt
            showDataDialog(table, "Lịch sử đăng nhập - User ID " + userId,
                    "Không có lịch sử đăng nhập cho người dùng này.");
        } catch (SQLException ex) {
            showDaoError("Không thể tải lịch sử đăng nhập", ex);
        }
    }

    private void showSelectedUserFriends() {
        Long userId = getSelectedUserId();
        if (userId == null) return;

        try {
            List<UserDAO.Friend> records = userDAO.findFriends(userId);
            String[] columns = {"ID", "Tên đăng nhập", "Họ và tên", "Email", "Ngày kết bạn"};
            DefaultTableModel model = new DefaultTableModel(columns, 0) {
                @Override public boolean isCellEditable(int row, int column) { return false; }
                @Override public Class<?> getColumnClass(int column) {
                    return column == 0 ? Long.class : String.class;
                }
            };

            DateTimeFormatter timestampFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
                    .withZone(java.time.ZoneId.systemDefault());

            for (UserDAO.Friend friend : records) {
                model.addRow(new Object[]{
                        friend.getId(), friend.getUsername(), friend.getFullName(),
                        friend.getEmail(),
                        friend.getCreatedAt() == null ? "" : timestampFormat.format(friend.getCreatedAt())
                });
            }

            JTable table = createDialogTable(model,
                    new int[]{52, 64, 76},                    // ID
                    new int[]{115, 150, 245},                 // Tên đăng nhập
                    new int[]{135, 190, Integer.MAX_VALUE},   // Họ và tên
                    new int[]{170, 270, Integer.MAX_VALUE},   // Email
                    new int[]{135, 155, 200});                // Ngày kết bạn
            showDataDialog(table, "Danh sách bạn bè - User ID " + userId,
                    "Người dùng này chưa có bạn bè.");
        } catch (SQLException ex) {
            showDaoError("Không thể tải danh sách bạn bè", ex);
        }
    }

    private JTable createDialogTable(DefaultTableModel model, int[]... widths) {
        JTable table = AdminTableStyle.create(model, widths);
        table.setRowHeight(30);
        table.setFont(new Font("Arial", Font.PLAIN, 13));
        table.getTableHeader().setFont(new Font("Arial", Font.BOLD, 13));
        table.getTableHeader().setBackground(new Color(240, 243, 248));
        table.setSelectionBackground(new Color(225, 235, 250));
        table.setShowVerticalLines(false);
        table.setFillsViewportHeight(true);
        table.setAutoCreateRowSorter(true);
        table.getTableHeader().setReorderingAllowed(false);
        return table;
    }

    private void showDataDialog(JTable table, String title, String emptyMessage) {
        if (table.getRowCount() == 0) {
            JOptionPane.showMessageDialog(this, emptyMessage, title, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(850, 320));
        JOptionPane.showMessageDialog(this, scroll, title, JOptionPane.PLAIN_MESSAGE);
    }

    private void showDaoError(String message, SQLException ex) {
        JOptionPane.showMessageDialog(
                this, message + ".\n\nChi tiết: " + ex.getMessage(),
                "Lỗi cơ sở dữ liệu", JOptionPane.ERROR_MESSAGE
        );
    }

    /**
     * Xóa mềm tài khoản đang được chọn (đánh dấu deleted_at).
     */
    private void deleteSelectedUser() {
        int viewRow = userTable.getSelectedRow();

        if (viewRow < 0) {
            JOptionPane.showMessageDialog(
                    this,
                    "Vui lòng chọn một người dùng trong bảng trước.",
                    "Chưa chọn người dùng",
                    JOptionPane.WARNING_MESSAGE
            );
            return;
        }

        int modelRow = userTable.convertRowIndexToModel(viewRow);
        long userId = ((Number) tableModel.getValueAt(modelRow, 0)).longValue();
        String username = String.valueOf(tableModel.getValueAt(modelRow, 1));

        int confirmation = JOptionPane.showConfirmDialog(
                this,
                "Bạn có chắc chắn muốn xóa tài khoản '" + username + "'?\\n"
                        + "Tài khoản sẽ được ẩn khỏi danh sách, nhưng dữ liệu vẫn được giữ trong cơ sở dữ liệu.",
                "Xác nhận xóa người dùng",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE
        );

        if (confirmation != JOptionPane.YES_OPTION) {
            return;
        }

        try {
            userDAO.softDeleteUser(userId);

            JOptionPane.showMessageDialog(
                    this,
                    "Đã xóa người dùng thành công.",
                    "Thành công",
                    JOptionPane.INFORMATION_MESSAGE
            );

            loadUsers();
        } catch (SQLException | IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(
                    this,
                    "Không thể xóa người dùng.\\n\\nChi tiết: " + ex.getMessage(),
                    "Lỗi xóa người dùng",
                    JOptionPane.ERROR_MESSAGE
            );
        }
    }

    /**
     * Khóa hoặc mở khóa tài khoản đang được chọn.
     */
    private void toggleSelectedUserLock() {
        int viewRow = userTable.getSelectedRow();

        if (viewRow < 0) {
            JOptionPane.showMessageDialog(
                    this,
                    "Vui lòng chọn một người dùng trong bảng trước.",
                    "Chưa chọn người dùng",
                    JOptionPane.WARNING_MESSAGE
            );
            return;
        }

        int modelRow = userTable.convertRowIndexToModel(viewRow);
        long userId = ((Number) tableModel.getValueAt(modelRow, 0)).longValue();
        String currentStatus = String.valueOf(tableModel.getValueAt(modelRow, 7));
        boolean currentlyLocked = "Đã khóa".equals(currentStatus);
        boolean lockAccount = !currentlyLocked;

        String action = lockAccount ? "khóa" : "mở khóa";
        int confirmation = JOptionPane.showConfirmDialog(
                this,
                "Bạn có chắc chắn muốn " + action + " tài khoản này?",
                "Xác nhận " + action + " tài khoản",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE
        );

        if (confirmation != JOptionPane.YES_OPTION) {
            return;
        }

        try {
            userDAO.setLocked(userId, lockAccount);

            JOptionPane.showMessageDialog(
                    this,
                    lockAccount
                            ? "Đã khóa tài khoản thành công."
                            : "Đã mở khóa tài khoản thành công.",
                    "Thành công",
                    JOptionPane.INFORMATION_MESSAGE
            );

            loadUsers();
        } catch (SQLException | IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(
                    this,
                    "Không thể " + action + " tài khoản.\\n\\nChi tiết: " + ex.getMessage(),
                    "Lỗi cập nhật trạng thái",
                    JOptionPane.ERROR_MESSAGE
            );
        }
    }

    private void addFormRow(
            JPanel form,
            GridBagConstraints gbc,
            int row,
            String label,
            JComponent field
    ) {
        gbc.gridy = row;

        gbc.gridx = 0;
        gbc.weightx = 0;
        form.add(new JLabel(label), gbc);

        gbc.gridx = 1;
        gbc.weightx = 1;
        form.add(field, gbc);
    }

    /**
     * Truy vấn dữ liệu từ PostgreSQL thông qua UserDAO và cập nhật JTable.
     */
    private void loadUsers() {
        if (tableModel == null) {
            return;
        }

        String keyword = searchField == null ? "" : searchField.getText().trim();

        String selectedStatus = statusFilter == null
                ? "Tất cả trạng thái"
                : (String) statusFilter.getSelectedItem();

        String statusForDAO;
        if ("Đang hoạt động".equals(selectedStatus)) {
            statusForDAO = "active";
        } else if ("Đã khóa".equals(selectedStatus)) {
            statusForDAO = "locked";
        } else {
            statusForDAO = "all";
        }

        try {
            List<User> users = userDAO.findUsers(
                    keyword,
                    statusForDAO,
                    SortBy.NAME
            );

            tableModel.setRowCount(0);

            for (User user : users) {
                tableModel.addRow(new Object[]{
                        user.getId(),
                        user.getUsername(),
                        user.getFullName(),
                        nullToEmpty(user.getAddress()),
                        user.getEmail(),
                        formatGender(user.getGender()),
                        user.getDateOfBirth() == null
                                ? ""
                                : user.getDateOfBirth().format(DATE_FORMAT),
                        user.isLocked() ? "Đã khóa" : "Đang hoạt động",
                        user.getCreatedAt()
                });
            }

        } catch (SQLException ex) {
            ex.printStackTrace();

            JOptionPane.showMessageDialog(
                    this,
                    "Không thể tải danh sách người dùng từ cơ sở dữ liệu.\n"
                            + "Vui lòng kiểm tra kết nối PostgreSQL và cấu hình database.\n\n"
                            + "Chi tiết: " + ex.getMessage(),
                    "Lỗi tải dữ liệu",
                    JOptionPane.ERROR_MESSAGE
            );
        }
    }

    private String formatGender(String gender) {
        if (gender == null || gender.isBlank()) {
            return "";
        }

        switch (gender.toLowerCase()) {
            case "male":
                return "Nam";
            case "female":
                return "Nữ";
            case "other":
                return "Khác";
            default:
                return gender;
        }
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
