package admin;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableModel;
import java.awt.Component;
import java.awt.event.MouseEvent;

/**
 * Căn lề và quy định độ rộng cho bảng Admin, không thay đổi dữ liệu trong model.
 */
final class AdminTableStyle {
    private AdminTableStyle() {
    }

    /**
     * Mỗi phần tử widths chứa độ rộng tối thiểu, ưu tiên và tối đa của một cột.
     */
    static JTable create(TableModel model, int[]... widths) {
        JTable table = new JTable(model) {
            @Override
            public boolean getScrollableTracksViewportWidth() {
                if (getParent() instanceof JViewport viewport) {
                    int minWidth = 0;
                    for (int i = 0; i < getColumnCount(); i++) {
                        minWidth += getColumnModel().getColumn(i).getMinWidth();
                    }
                    return getAutoResizeMode() != AUTO_RESIZE_OFF
                            && viewport.getExtentSize().width >= minWidth;
                }
                return super.getScrollableTracksViewportWidth();
            }

            @Override
            public String getToolTipText(MouseEvent event) {
                int row = rowAtPoint(event.getPoint());
                int column = columnAtPoint(event.getPoint());
                if (row < 0 || column < 0) return null;
                Object value = getValueAt(row, column);
                return value == null ? null : value.toString();
            }
        };
        configure(table, widths);
        return table;
    }

    private static void configure(JTable table, int[]... widths) {
        if (table.getColumnCount() != widths.length) {
            throw new IllegalArgumentException("Expected one width specification per column");
        }

        table.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
        DefaultTableCellRenderer renderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(
                    JTable table, Object value, boolean isSelected,
                    boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(table, value, isSelected,
                        hasFocus, row, column);
                setHorizontalAlignment(SwingConstants.LEFT);
                setBorder(BorderFactory.createCompoundBorder(
                        getBorder(), BorderFactory.createEmptyBorder(0, 8, 0, 8)));
                return this;
            }
        };

        for (int i = 0; i < widths.length; i++) {
            TableColumn column = table.getColumnModel().getColumn(i);
            column.setMinWidth(widths[i][0]);
            column.setMaxWidth(widths[i][2]);
            column.setPreferredWidth(widths[i][1]);
            column.setWidth(widths[i][1]);
            column.setCellRenderer(renderer);
        }
    }
}
