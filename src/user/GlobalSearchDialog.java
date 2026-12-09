package user;

import user.dao.MessageDAO;
import user.service.ChatClient;
import user.service.UserSession;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Hộp thoại Tìm kiếm toàn cục (GlobalSearchDialog — U11g)
 * Tìm kiếm chuỗi tin nhắn trên toàn bộ các cuộc trò chuyện (1-1 và nhóm chat) của người dùng hiện tại
 * trực tiếp từ PostgreSQL qua {@link MessageDAO} (hỗ trợ tiếng Việt không dấu, tôn trọng xóa per-user).
 *
 * <p>Click kết quả sẽ tự động mở đúng cuộc trò chuyện, nạp lịch sử và cuộn tới đúng bong bóng tin nhắn đó.
 */
public class GlobalSearchDialog extends JDialog {

    private static final String SEARCH_PLACEHOLDER = "Nhập từ khóa tìm kiếm tin nhắn trên tất cả hội thoại...";

    public interface OnSearchResultSelectedListener {
        void onSearchResultSelected(ChatDataModels.Conversation conversation,
                                    ChatDataModels.ChatMessage message,
                                    int messageIndex);
    }

    private final List<ChatDataModels.Conversation> allConversations;
    private final OnSearchResultSelectedListener listener;
    private final MessageDAO messageDAO = new MessageDAO();
    private final AtomicLong searchSequence = new AtomicLong(0);
    private final Timer debounceTimer;

    private JTextField txtSearch;
    private JLabel lblResultCount;
    private JPanel resultsContainer;

    // Bộ lọc: 0 = Tất cả, 1 = Cá nhân, 2 = Nhóm
    private int currentFilter = 0;
    private JButton btnFilterAll;
    private JButton btnFilterDirect;
    private JButton btnFilterGroup;

    private final List<ChatDataModels.GlobalSearchResult> searchResults = new ArrayList<>();
    private final List<SearchResultCard> resultCards = new ArrayList<>();

    public GlobalSearchDialog(Window parent,
                              List<ChatDataModels.Conversation> allConversations,
                              OnSearchResultSelectedListener listener) {
        super(parent, "Tìm kiếm tin nhắn trên toàn bộ cuộc trò chuyện", ModalityType.MODELESS);
        this.allConversations = allConversations != null ? allConversations : new ArrayList<>();
        this.listener = listener;
        this.debounceTimer = new Timer(180, e -> executeSearchNow());
        this.debounceTimer.setRepeats(false);

        initComponents();
        setupShortcuts();
    }

    private void initComponents() {
        setSize(700, 600);
        setMinimumSize(new Dimension(580, 450));
        setLocationRelativeTo(getParent());
        setLayout(new BorderLayout());

        UserUITheme.applyGlobalTheme();
        getContentPane().setBackground(UserUITheme.COLOR_BACKGROUND);

        // 1. TOP: Header với ô nhập tìm kiếm lớn phong cách Spotlight / Command Palette
        JPanel topPanel = new JPanel();
        topPanel.setLayout(new BoxLayout(topPanel, BoxLayout.Y_AXIS));
        topPanel.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
        topPanel.setBorder(new CompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UserUITheme.COLOR_BORDER),
                new EmptyBorder(14, 18, 12, 18)
        ));

        // Ô tìm kiếm chính
        JPanel searchBox = new UserUITheme.RoundedPanel(10, new Color(245, 247, 250), UserUITheme.COLOR_BORDER);
        searchBox.setLayout(new BorderLayout(10, 0));
        searchBox.setBorder(new EmptyBorder(8, 14, 8, 14));
        searchBox.setMaximumSize(new Dimension(Integer.MAX_VALUE, 46));

        JLabel iconSearch = new JLabel(ChatIcons.createSearchIcon(16, UserUITheme.COLOR_PRIMARY));
        searchBox.add(iconSearch, BorderLayout.WEST);

        txtSearch = new JTextField();
        txtSearch.setFont(new Font(UserUITheme.FONT_FAMILY, Font.PLAIN, 15));
        txtSearch.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
        txtSearch.setBackground(new Color(245, 247, 250));
        txtSearch.setBorder(null);
        txtSearch.setCaretColor(UserUITheme.COLOR_PRIMARY);

        txtSearch.setText(SEARCH_PLACEHOLDER);
        txtSearch.setForeground(UserUITheme.COLOR_TEXT_MUTED);

        txtSearch.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusGained(java.awt.event.FocusEvent e) {
                if (txtSearch.getText().equals(SEARCH_PLACEHOLDER)) {
                    txtSearch.setText("");
                    txtSearch.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
                }
            }

            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                if (txtSearch.getText().trim().isEmpty()) {
                    txtSearch.setText(SEARCH_PLACEHOLDER);
                    txtSearch.setForeground(UserUITheme.COLOR_TEXT_MUTED);
                }
            }
        });

        txtSearch.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { scheduleSearch(); }
            @Override public void removeUpdate(DocumentEvent e) { scheduleSearch(); }
            @Override public void changedUpdate(DocumentEvent e) { scheduleSearch(); }
        });

        searchBox.add(txtSearch, BorderLayout.CENTER);

        JButton btnClear = new JButton("X");
        btnClear.setFont(new Font("Arial", Font.BOLD, 12));
        btnClear.setForeground(UserUITheme.COLOR_TEXT_MUTED);
        btnClear.setBorderPainted(false);
        btnClear.setContentAreaFilled(false);
        btnClear.setFocusPainted(false);
        btnClear.setCursor(new Cursor(Cursor.HAND_CURSOR));
        btnClear.addActionListener(e -> {
            txtSearch.setText("");
            txtSearch.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
            txtSearch.requestFocusInWindow();
            executeSearchNow();
        });
        searchBox.add(btnClear, BorderLayout.EAST);

        topPanel.add(searchBox);
        topPanel.add(Box.createVerticalStrut(10));

        // Thanh công cụ bộ lọc (Chips) và Đếm kết quả
        JPanel filterRow = new JPanel(new BorderLayout());
        filterRow.setOpaque(false);
        filterRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));

        JPanel chipsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        chipsPanel.setOpaque(false);

        btnFilterAll = createFilterChip("Tất cả", true);
        btnFilterDirect = createFilterChip("Cá nhân (1-1)", false);
        btnFilterGroup = createFilterChip("Nhóm chat", false);

        btnFilterAll.addActionListener(e -> setFilter(0));
        btnFilterDirect.addActionListener(e -> setFilter(1));
        btnFilterGroup.addActionListener(e -> setFilter(2));

        chipsPanel.add(btnFilterAll);
        chipsPanel.add(btnFilterDirect);
        chipsPanel.add(btnFilterGroup);
        filterRow.add(chipsPanel, BorderLayout.WEST);

        lblResultCount = new JLabel("Nhập từ khóa để bắt đầu");
        lblResultCount.setFont(UserUITheme.FONT_SMALL);
        lblResultCount.setForeground(UserUITheme.COLOR_TEXT_SECONDARY);
        filterRow.add(lblResultCount, BorderLayout.EAST);

        topPanel.add(filterRow);
        add(topPanel, BorderLayout.NORTH);

        // 2. CENTER: Vùng hiển thị kết quả tìm kiếm cuộn mượt mà
        resultsContainer = new JPanel();
        resultsContainer.setLayout(new BoxLayout(resultsContainer, BoxLayout.Y_AXIS));
        resultsContainer.setBackground(UserUITheme.COLOR_BACKGROUND);
        resultsContainer.setBorder(new EmptyBorder(12, 16, 12, 16));

        JScrollPane scrollPane = new JScrollPane(resultsContainer);
        scrollPane.setBorder(null);
        scrollPane.getVerticalScrollBar().setUnitIncrement(16);
        scrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        add(scrollPane, BorderLayout.CENTER);

        showInitialState();

        // 3. BOTTOM: Hướng dẫn phím tắt
        JPanel bottomHint = new JPanel(new BorderLayout());
        bottomHint.setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
        bottomHint.setBorder(new CompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UserUITheme.COLOR_BORDER),
                new EmptyBorder(8, 18, 8, 18)
        ));

        JLabel lblKeyHint = new JLabel("Mẹo: Nhấn phím Enter để chọn kết quả đầu tiên • Esc để đóng");
        lblKeyHint.setFont(UserUITheme.FONT_TIMESTAMP);
        lblKeyHint.setForeground(UserUITheme.COLOR_TEXT_MUTED);
        bottomHint.add(lblKeyHint, BorderLayout.WEST);

        JButton btnClose = UserUITheme.createSecondaryButton("Đóng");
        btnClose.setFont(UserUITheme.FONT_SMALL);
        btnClose.setBorder(new EmptyBorder(4, 12, 4, 12));
        btnClose.addActionListener(e -> dispose());
        bottomHint.add(btnClose, BorderLayout.EAST);

        add(bottomHint, BorderLayout.SOUTH);
    }

    @Override
    public void dispose() {
        debounceTimer.stop();
        super.dispose();
    }

    public String getCurrentKeyword() {
        String text = txtSearch != null ? txtSearch.getText().trim() : "";
        if (SEARCH_PLACEHOLDER.equals(text)) {
            return "";
        }
        return text;
    }

    private JButton createFilterChip(String text, boolean active) {
        JButton btn = new JButton(text);
        btn.setFont(UserUITheme.FONT_SMALL);
        btn.setFocusPainted(false);
        btn.setCursor(new Cursor(Cursor.HAND_CURSOR));
        applyFilterChipStyle(btn, active);
        return btn;
    }

    private void applyFilterChipStyle(JButton btn, boolean active) {
        btn.setUI(new javax.swing.plaf.basic.BasicButtonUI());
        if (active) {
            btn.setBackground(UserUITheme.COLOR_PRIMARY);
            btn.setForeground(Color.WHITE);
            btn.setBorder(new CompoundBorder(
                    new UserUITheme.RoundedLineBorder(UserUITheme.COLOR_PRIMARY, 6, 1),
                    new EmptyBorder(4, 12, 4, 12)
            ));
        } else {
            btn.setBackground(new Color(245, 247, 250));
            btn.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
            btn.setBorder(new CompoundBorder(
                    new UserUITheme.RoundedLineBorder(UserUITheme.COLOR_BORDER, 6, 1),
                    new EmptyBorder(4, 12, 4, 12)
            ));
        }
    }

    private void setFilter(int filterIndex) {
        this.currentFilter = filterIndex;
        applyFilterChipStyle(btnFilterAll, filterIndex == 0);
        applyFilterChipStyle(btnFilterDirect, filterIndex == 1);
        applyFilterChipStyle(btnFilterGroup, filterIndex == 2);
        executeSearchNow();
    }

    private void setupShortcuts() {
        getRootPane().registerKeyboardAction(
                e -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW
        );

        txtSearch.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    if (debounceTimer.isRunning()) {
                        debounceTimer.stop();
                        executeSearchNow();
                    } else if (!searchResults.isEmpty()) {
                        selectResult(searchResults.get(0));
                    }
                }
            }
        });
    }

    private void showInitialState() {
        resultsContainer.removeAll();
        JPanel emptyBox = new JPanel(new GridBagLayout());
        emptyBox.setOpaque(false);
        emptyBox.setBorder(new EmptyBorder(60, 20, 60, 20));

        JPanel inner = new JPanel();
        inner.setLayout(new BoxLayout(inner, BoxLayout.Y_AXIS));
        inner.setOpaque(false);

        JLabel icon = new JLabel("🔍");
        icon.setFont(new Font("Segoe UI Emoji", Font.PLAIN, 40));
        icon.setAlignmentX(Component.CENTER_ALIGNMENT);
        inner.add(icon);
        inner.add(Box.createVerticalStrut(10));

        JLabel title = new JLabel("Tìm kiếm tin nhắn trong tất cả cuộc trò chuyện");
        title.setFont(UserUITheme.FONT_TITLE_SMALL);
        title.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
        title.setAlignmentX(Component.CENTER_ALIGNMENT);
        inner.add(title);
        inner.add(Box.createVerticalStrut(4));

        JLabel sub = new JLabel("Hỗ trợ tìm kiếm tiếng Việt có dấu và không dấu trên toàn bộ lịch sử");
        sub.setFont(UserUITheme.FONT_SMALL);
        sub.setForeground(UserUITheme.COLOR_TEXT_MUTED);
        sub.setAlignmentX(Component.CENTER_ALIGNMENT);
        inner.add(sub);

        emptyBox.add(inner);
        resultsContainer.add(emptyBox);
        resultsContainer.revalidate();
        resultsContainer.repaint();
    }

    private void showStatusState(String titleText, String subText) {
        resultsContainer.removeAll();
        JPanel box = new JPanel(new GridBagLayout());
        box.setOpaque(false);
        box.setBorder(new EmptyBorder(60, 20, 60, 20));

        JPanel inner = new JPanel();
        inner.setLayout(new BoxLayout(inner, BoxLayout.Y_AXIS));
        inner.setOpaque(false);

        JLabel title = new JLabel(titleText);
        title.setFont(UserUITheme.FONT_BODY_BOLD);
        title.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
        title.setAlignmentX(Component.CENTER_ALIGNMENT);
        inner.add(title);

        if (subText != null && !subText.isEmpty()) {
            inner.add(Box.createVerticalStrut(4));
            JLabel sub = new JLabel(subText);
            sub.setFont(UserUITheme.FONT_SMALL);
            sub.setForeground(UserUITheme.COLOR_TEXT_MUTED);
            sub.setAlignmentX(Component.CENTER_ALIGNMENT);
            inner.add(sub);
        }

        box.add(inner);
        resultsContainer.add(box);
        resultsContainer.revalidate();
        resultsContainer.repaint();
    }

    private void scheduleSearch() {
        String keyword = getCurrentKeyword();
        if (keyword.isEmpty()) {
            debounceTimer.stop();
            searchSequence.incrementAndGet();
            searchResults.clear();
            resultCards.clear();
            showInitialState();
            lblResultCount.setText("Nhập từ khóa để bắt đầu");
            return;
        }
        if (UserSession.getInstance().isLoggedIn()) {
            debounceTimer.restart();
        } else {
            executeSearchNow();
        }
    }

    private void executeSearchNow() {
        String keyword = getCurrentKeyword();
        if (keyword.isEmpty()) {
            searchSequence.incrementAndGet();
            searchResults.clear();
            resultCards.clear();
            showInitialState();
            lblResultCount.setText("Nhập từ khóa để bắt đầu");
            return;
        }

        long currentUserId = UserSession.getInstance().getCurrentUserId();
        if (currentUserId <= 0) {
            executeInMemorySearch(keyword);
            return;
        }

        final long seq = searchSequence.incrementAndGet();
        final int filterSnapshot = currentFilter;
        final Set<Long> onlineSnapshot = getRealtimeOnlineUserIds();

        lblResultCount.setText("Đang tìm kiếm...");
        showStatusState("Đang tìm kiếm \"" + keyword + "\"...", "Đang truy vấn tất cả các cuộc trò chuyện của bạn");

        SwingWorker<List<ChatDataModels.GlobalSearchResult>, Void> worker = new SwingWorker<>() {
            @Override
            protected List<ChatDataModels.GlobalSearchResult> doInBackground() throws Exception {
                return messageDAO.searchMessagesGlobal(currentUserId, keyword, filterSnapshot, onlineSnapshot);
            }

            @Override
            protected void done() {
                if (seq != searchSequence.get()) {
                    return;
                }
                try {
                    List<ChatDataModels.GlobalSearchResult> results = get();
                    renderSearchResults(results, keyword);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    String detail = (cause != null && cause.getMessage() != null)
                            ? cause.getMessage() : ex.getMessage();
                    lblResultCount.setText("Lỗi tìm kiếm");
                    showStatusState("Không thể tìm kiếm tin nhắn", detail);
                }
            }
        };
        worker.execute();
    }

    private void executeInMemorySearch(String keyword) {
        List<ChatDataModels.GlobalSearchResult> found = new ArrayList<>();
        String kwNorm = normalizeVietnamese(keyword);

        for (ChatDataModels.Conversation conv : allConversations) {
            if (currentFilter == 1 && conv.isGroup()) continue;
            if (currentFilter == 2 && !conv.isGroup()) continue;

            List<ChatDataModels.ChatMessage> msgs = conv.getMessages();
            for (int i = 0; i < msgs.size(); i++) {
                ChatDataModels.ChatMessage msg = msgs.get(i);
                String content = msg.getContent() != null ? msg.getContent() : "";
                if (content.toLowerCase(Locale.ROOT).contains(keyword.toLowerCase(Locale.ROOT))
                        || (!kwNorm.isEmpty() && normalizeVietnamese(content).contains(kwNorm))) {
                    found.add(new ChatDataModels.GlobalSearchResult(conv, msg, i, content));
                }
            }
        }
        renderSearchResults(found, keyword);
    }

    private void renderSearchResults(List<ChatDataModels.GlobalSearchResult> results, String keyword) {
        resultsContainer.removeAll();
        searchResults.clear();
        resultCards.clear();

        if (results == null || results.isEmpty()) {
            lblResultCount.setText("Không tìm thấy kết quả");
            showStatusState("Không tìm thấy tin nhắn nào chứa \"" + keyword + "\"",
                    "Vui lòng thử lại với từ khóa khác hoặc đổi bộ lọc");
            return;
        }

        searchResults.addAll(results);
        lblResultCount.setText("Tìm thấy " + searchResults.size() + " tin nhắn phù hợp");
        for (ChatDataModels.GlobalSearchResult res : searchResults) {
            SearchResultCard card = new SearchResultCard(res, keyword);
            resultCards.add(card);
            resultsContainer.add(card);
            resultsContainer.add(Box.createVerticalStrut(8));
        }

        resultsContainer.revalidate();
        resultsContainer.repaint();
    }

    private Set<Long> getRealtimeOnlineUserIds() {
        ChatClient client = UserSession.getInstance().getChatClient();
        if (client != null && client.isConnected()) {
            return client.getOnlineUserIds();
        }
        return Collections.emptySet();
    }

    private void selectResult(ChatDataModels.GlobalSearchResult res) {
        if (listener != null) {
            listener.onSearchResultSelected(res.getConversation(), res.getMessage(), res.getMessageIndex());
        }
        dispose();
    }

    private static String normalizeVietnamese(String text) {
        if (text == null || text.isEmpty()) return "";
        return Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd')
                .replace('Đ', 'D')
                .toLowerCase(Locale.ROOT);
    }

    private static String foldChar(char ch) {
        if (ch == 'đ' || ch == 'Đ') return "d";
        String decomposed = Normalizer.normalize(String.valueOf(ch), Normalizer.Form.NFD);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < decomposed.length(); i++) {
            char c = decomposed.charAt(i);
            int type = Character.getType(c);
            if (type != Character.NON_SPACING_MARK
                    && type != Character.COMBINING_SPACING_MARK
                    && type != Character.ENCLOSING_MARK) {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /**
     * Thẻ hiển thị một kết quả tìm kiếm tin nhắn
     */
    private class SearchResultCard extends JPanel {
        private final ChatDataModels.GlobalSearchResult result;
        private boolean isHover = false;

        public SearchResultCard(ChatDataModels.GlobalSearchResult result, String keyword) {
            this.result = result;
            setLayout(new BorderLayout(10, 6));
            setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
            setBorder(new CompoundBorder(
                    new UserUITheme.RoundedLineBorder(UserUITheme.COLOR_BORDER, 8, 1),
                    new EmptyBorder(10, 14, 10, 14)
            ));
            setCursor(new Cursor(Cursor.HAND_CURSOR));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 84));

            ChatDataModels.Conversation conv = result.getConversation();
            ChatDataModels.ChatMessage msg = result.getMessage();

            // 1. Dòng trên: Avatar + Tên cuộc trò chuyện + Badge loại + Thời gian
            JPanel topRow = new JPanel(new BorderLayout(8, 0));
            topRow.setOpaque(false);

            JPanel infoLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
            infoLeft.setOpaque(false);

            AvatarComponent avatar = new AvatarComponent(conv.getTitle(), 28, conv.getAvatarColor(), conv.isGroup(), null);
            infoLeft.add(avatar);

            JLabel lblConvTitle = new JLabel(conv.getTitle());
            lblConvTitle.setFont(UserUITheme.FONT_BODY_BOLD);
            lblConvTitle.setForeground(UserUITheme.COLOR_TEXT_PRIMARY);
            infoLeft.add(lblConvTitle);

            JPanel badge = createTypeBadge(conv.isGroup());
            infoLeft.add(badge);

            if (msg.isEncrypted() || conv.isEncrypted()) {
                JPanel e2eeBadge = new JPanel(new FlowLayout(FlowLayout.CENTER, 4, 1));
                e2eeBadge.setOpaque(true);
                e2eeBadge.setBackground(new Color(236, 253, 245));
                e2eeBadge.setBorder(new UserUITheme.RoundedLineBorder(new Color(167, 243, 208), 6, 1));
                JLabel lockLbl = new JLabel(ChatIcons.createLockIcon(9, new Color(5, 150, 105)));
                JLabel e2eeLbl = new JLabel("E2EE");
                e2eeLbl.setFont(new Font(UserUITheme.FONT_FAMILY, Font.BOLD, 9));
                e2eeLbl.setForeground(new Color(5, 150, 105));
                e2eeBadge.add(lockLbl);
                e2eeBadge.add(e2eeLbl);
                infoLeft.add(e2eeBadge);
            }

            topRow.add(infoLeft, BorderLayout.WEST);

            JLabel lblTime = new JLabel(msg.getTimestamp() != null ? msg.getTimestamp() : "");
            lblTime.setFont(UserUITheme.FONT_TIMESTAMP);
            lblTime.setForeground(UserUITheme.COLOR_TEXT_MUTED);
            topRow.add(lblTime, BorderLayout.EAST);

            add(topRow, BorderLayout.NORTH);

            // 2. Dòng dưới: Tên người gửi + Nội dung highlight từ khóa
            JPanel contentBox = new JPanel(new BorderLayout(6, 0));
            contentBox.setOpaque(false);
            contentBox.setBorder(new EmptyBorder(2, 36, 0, 0));

            String sender = msg.isSelf() ? "Bạn: " : ((msg.getSenderName() != null ? msg.getSenderName() : "Người dùng") + ": ");
            String highlightedHtml = createHighlightedHtml(sender, msg.getContent(), keyword);

            JLabel lblContent = new JLabel(highlightedHtml);
            lblContent.setFont(UserUITheme.FONT_BODY);
            contentBox.add(lblContent, BorderLayout.CENTER);

            add(contentBox, BorderLayout.CENTER);

            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    isHover = true;
                    setBackground(UserUITheme.COLOR_ITEM_HOVER);
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    isHover = false;
                    setBackground(UserUITheme.COLOR_CARD_BACKGROUND);
                    repaint();
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    selectResult(result);
                }
            });
        }

        private JPanel createTypeBadge(boolean isGroup) {
            JPanel b = new JPanel(new FlowLayout(FlowLayout.CENTER, 4, 1));
            b.setOpaque(true);
            if (isGroup) {
                b.setBackground(new Color(230, 240, 255));
                b.setBorder(new UserUITheme.RoundedLineBorder(new Color(180, 210, 250), 6, 1));
                JLabel l = new JLabel("Nhóm");
                l.setFont(new Font(UserUITheme.FONT_FAMILY, Font.BOLD, 10));
                l.setForeground(UserUITheme.COLOR_PRIMARY);
                b.add(l);
            } else {
                b.setBackground(new Color(240, 244, 248));
                b.setBorder(new UserUITheme.RoundedLineBorder(new Color(220, 226, 235), 6, 1));
                JLabel l = new JLabel("Cá nhân");
                l.setFont(new Font(UserUITheme.FONT_FAMILY, Font.PLAIN, 10));
                l.setForeground(UserUITheme.COLOR_TEXT_SECONDARY);
                b.add(l);
            }
            return b;
        }

        private String createHighlightedHtml(String sender, String content, String keyword) {
            String rawContent = content != null ? content : "";
            String normKw = normalizeVietnamese(keyword != null ? keyword.trim() : "");
            if (normKw.isEmpty()) {
                return "<html><body style='font-family: sans-serif; font-size: 11px; color: #1E293B;'>"
                        + "<b>" + escapeHtml(sender) + "</b>" + escapeHtml(rawContent) + "</body></html>";
            }

            StringBuilder normBuilder = new StringBuilder(rawContent.length());
            int[] indexMap = new int[rawContent.length() * 2 + 1];
            int mapLen = 0;
            for (int i = 0; i < rawContent.length(); i++) {
                String folded = foldChar(rawContent.charAt(i));
                for (int k = 0; k < folded.length(); k++) {
                    if (mapLen < indexMap.length) {
                        indexMap[mapLen++] = i;
                    }
                    normBuilder.append(folded.charAt(k));
                }
            }

            String normContent = normBuilder.toString();
            StringBuilder html = new StringBuilder();
            int lastOrigPos = 0;
            int searchFrom = 0;
            while (searchFrom <= normContent.length() - normKw.length()) {
                int found = normContent.indexOf(normKw, searchFrom);
                if (found < 0) break;
                int endNorm = found + normKw.length() - 1;
                if (found < mapLen && endNorm < mapLen) {
                    int origStart = indexMap[found];
                    int origEnd = Math.min(indexMap[endNorm] + 1, rawContent.length());
                    if (origStart >= lastOrigPos) {
                        html.append(escapeHtml(rawContent.substring(lastOrigPos, origStart)));
                        html.append("<span style='background-color: #FEF08A; color: #1E293B; font-weight: bold;'>");
                        html.append(escapeHtml(rawContent.substring(origStart, origEnd)));
                        html.append("</span>");
                        lastOrigPos = origEnd;
                    }
                }
                searchFrom = found + normKw.length();
            }
            if (lastOrigPos < rawContent.length()) {
                html.append(escapeHtml(rawContent.substring(lastOrigPos)));
            }

            return "<html><body style='font-family: sans-serif; font-size: 11px; color: #1E293B;'>"
                    + "<b>" + escapeHtml(sender) + "</b>" + html + "</body></html>";
        }
    }
}
