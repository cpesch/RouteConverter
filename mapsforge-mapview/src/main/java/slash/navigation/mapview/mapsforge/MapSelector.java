/*
    This file is part of RouteConverter.

    RouteConverter is free software; you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation; either version 2 of the License, or
    (at your option) any later version.

    RouteConverter is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with RouteConverter; if not, write to the Free Software
    Foundation, Inc., 51 Franklin St, Fifth Floor, Boston, MA  02110-1301  USA

    Copyright (C) 2007 Christian Pesch. All Rights Reserved.
*/
package slash.navigation.mapview.mapsforge;

import com.intellij.uiDesigner.core.GridConstraints;
import com.intellij.uiDesigner.core.GridLayoutManager;
import org.mapsforge.map.model.MapViewPosition;
import slash.common.helpers.APIKeyRegistry;
import slash.navigation.gui.Application;
import slash.navigation.maps.item.Item;
import slash.navigation.maps.item.ItemComboBox;
import slash.navigation.maps.item.ItemTableModel;
import slash.navigation.maps.mapsforge.LocalMap;
import slash.navigation.maps.mapsforge.LocalTheme;
import slash.navigation.maps.mapsforge.MapsforgeMapManager;
import slash.navigation.maps.mapsforge.impl.MapsforgeFileMap;
import slash.navigation.maps.mapsforge.impl.TileDownloadMap;
import slash.navigation.maps.tileserver.TileServer;
import slash.navigation.mapview.mapsforge.helpers.WrappingHtmlLabel;
import slash.navigation.mapview.mapsforge.models.JoinedListComboBoxModel;
import slash.navigation.mapview.mapsforge.models.TableModelToComboBoxModelAdapter;
import slash.navigation.mapview.mapsforge.renderer.LocalMapListCellRenderer;
import slash.navigation.mapview.mapsforge.renderer.LocalThemeListCellRenderer;

import javax.swing.*;
import javax.swing.plaf.FontUIResource;
import javax.swing.text.StyleContext;
import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.lang.reflect.Method;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.intellij.uiDesigner.core.GridConstraints.*;
import static java.awt.Cursor.HAND_CURSOR;
import static java.awt.event.ItemEvent.SELECTED;
import static java.lang.Integer.MAX_VALUE;
import static java.util.Arrays.asList;
import static slash.common.helpers.ThreadHelper.invokeInAwtEventQueue;
import static slash.common.io.Transfer.toArray;
import static slash.navigation.gui.events.Range.asRange;
import static slash.navigation.gui.helpers.UIHelper.browse;
import static slash.navigation.maps.tileserver.ApiKeyResolver.KeyState.MISSING;
import static slash.navigation.mapview.mapsforge.renderer.LocalMapListCellRenderer.DOWNLOAD_MAP;
import static slash.navigation.mapview.mapsforge.renderer.LocalMapListCellRenderer.SEPARATOR_TO_DOWNLOAD_MAP;
import static slash.navigation.mapview.mapsforge.renderer.LocalThemeListCellRenderer.DOWNLOAD_THEME;
import static slash.navigation.mapview.mapsforge.renderer.LocalThemeListCellRenderer.SEPARATOR_TO_DOWNLOAD_THEME;

/**
 * The map and theme chooser panel of the mapsforge map view.
 *
 * @author Christian Pesch
 */

public class MapSelector {
    private static final Logger log = Logger.getLogger(MapSelector.class.getName());

    private static final GridConstraints MAP_SELECTOR_CONSTRAINTS = new GridConstraints(0, 0, 1, 1, ANCHOR_CENTER,
            FILL_BOTH, SIZEPOLICY_CAN_SHRINK | SIZEPOLICY_CAN_GROW, SIZEPOLICY_CAN_SHRINK | SIZEPOLICY_CAN_GROW,
            new Dimension(0, 0), new Dimension(0, 0), new Dimension(MAX_VALUE, MAX_VALUE), 0, false);
    private JPanel contentPane;
    private static final Integer PROTOTYPE_ZOOM_LEVEL = 22;
    private JComboBox<Integer> comboBoxZoom;
    private JComboBox<LocalMap> comboBoxMap;
    private JComboBox<LocalTheme> comboBoxTheme;
    private JPanel mapViewPanel;
    private JLabel labelCopyrightText;
    private boolean updatingZoom = false;
    private final ItemTableModel<TileServer> appliedOverlaysModel;
    private LocalMap displayedMap;

    public MapSelector(MapsforgeMapManager mapManager, final AwtGraphicMapView mapView,
                        ItemTableModel<TileServer> appliedOverlaysModel) {
        this.appliedOverlaysModel = appliedOverlaysModel;
        $$$setupUI$$$();
        mapViewPanel.add(mapView, MAP_SELECTOR_CONSTRAINTS);

        comboBoxZoom.setModel(new DefaultComboBoxModel<>());
        comboBoxZoom.addItemListener(e -> {
            if (e.getStateChange() != SELECTED || updatingZoom) {
                return;
            }
            Integer zoom = (Integer) e.getItem();
            mapView.setZoomLevel(zoom.byteValue());
        });
        // size the box from its widest value so the look and feel adds its own arrow button and insets;
        // a fixed pixel width showed three dots ... instead of the zoom level with the Windows system look
        comboBoxZoom.setPrototypeDisplayValue(PROTOTYPE_ZOOM_LEVEL);

        MapViewPosition mapViewPosition = mapView.getModel().mapViewPosition;
        mapViewPosition.addObserver(
                () -> zoomChanged(mapViewPosition.getZoomLevelMin(), mapViewPosition.getZoomLevelMax(), mapViewPosition.getZoomLevel()));

        comboBoxMap.setModel(new JoinedListComboBoxModel<>(
                new TableModelToComboBoxModelAdapter<>(mapManager.getSelectableMapsModel(), mapManager.getDisplayedMapModel()),
                asList(SEPARATOR_TO_DOWNLOAD_MAP, DOWNLOAD_MAP))
        );
        comboBoxMap.setKeySelectionManager(new DescriptionKeySelectionManager(SEPARATOR_TO_DOWNLOAD_MAP, DOWNLOAD_MAP));
        comboBoxMap.setPrototypeDisplayValue(new MapsforgeFileMap("Map", "http://mal.url", null, null, null));
        comboBoxMap.setRenderer(new LocalMapListCellRenderer());
        comboBoxMap.addItemListener(e -> {
            if (e.getStateChange() != SELECTED) {
                return;
            }
            LocalMap map = (LocalMap) e.getItem();
            comboBoxTheme.setEnabled(map.getType().isThemed());

            handleMapUpdate(map);
        });

        comboBoxTheme.setModel(new JoinedListComboBoxModel<>(
                new TableModelToComboBoxModelAdapter<>(mapManager.getAvailableThemesModel(), mapManager.getAppliedThemeModel()),
                asList(SEPARATOR_TO_DOWNLOAD_THEME, DOWNLOAD_THEME))
        );
        comboBoxTheme.setKeySelectionManager(new DescriptionKeySelectionManager(SEPARATOR_TO_DOWNLOAD_THEME, DOWNLOAD_THEME));
        comboBoxTheme.setPrototypeDisplayValue(mapManager.getAvailableThemesModel().getItem(0));
        comboBoxTheme.setRenderer(new LocalThemeListCellRenderer());
        LocalMap selectedItem = (LocalMap) comboBoxMap.getSelectedItem();
        comboBoxTheme.setEnabled(selectedItem != null && selectedItem.getType().isThemed());

        // applied overlays are also restored from preferences at startup, which doesn't run on the EDT
        appliedOverlaysModel.addTableModelListener(e -> invokeInAwtEventQueue(this::updateCopyrightLabel));

        if (selectedItem != null) {
            handleMapUpdate(selectedItem);
        }
    }

    private void handleMapUpdate(LocalMap map) {
        displayedMap = map;
        updateCopyrightLabel();
    }

    private void updateCopyrightLabel() {
        List<String> overlayTexts = appliedOverlaysModel.getItems().stream().map(TileServer::copyrightText).toList();
        String mapText = displayedMap != null ? displayedMap.getCopyrightText() : null;
        String text = combineCopyrightTexts(mapText, overlayTexts);
        labelCopyrightText.setText("<html>" + text);
        labelCopyrightText.setVisible(!text.isBlank());
    }

    static String combineCopyrightTexts(String mapText, List<String> overlayTexts) {
        StringBuilder result = new StringBuilder(mapText != null ? mapText : "");
        List<String> appended = new ArrayList<>();
        for (String overlayText : overlayTexts) {
            if (overlayText == null || overlayText.isBlank()) {
                continue;
            }
            if (overlayText.equals(mapText) || appended.contains(overlayText)) {
                continue;
            }
            if (!result.isEmpty()) {
                result.append("<br>");
            }
            result.append(overlayText);
            appended.add(overlayText);
        }
        return result.toString();
    }

    static int clampZoom(int zoomLevel, byte zoomLevelMin, byte zoomLevelMax) {
        if (zoomLevel < zoomLevelMin) {
            return zoomLevelMin;
        }
        if (zoomLevel > zoomLevelMax) {
            return zoomLevelMax;
        }
        return zoomLevel;
    }

    private void zoomChanged(byte zoomLevelMin, byte zoomLevelMax, int zoomLevel) {
        if (updatingZoom) {
            return;
        }

        updatingZoom = true;
        try {
            ComboBoxModel<Integer> model = comboBoxZoom.getModel();
            if (model.getSize() == 0 ||
                    model.getElementAt(0) != zoomLevelMin ||
                    model.getElementAt(model.getSize() - 1) != zoomLevelMax) {
                comboBoxZoom.setModel(new DefaultComboBoxModel<>(toArray(asRange(zoomLevelMin, zoomLevelMax))));
            }

            int clampedZoomLevel = clampZoom(zoomLevel, zoomLevelMin, zoomLevelMax);
            Integer selectedItem = (Integer) comboBoxZoom.getSelectedItem();
            if (selectedItem != null && selectedItem == clampedZoomLevel) {
                return;
            }

            try {
                comboBoxZoom.setSelectedItem(clampedZoomLevel);
            } catch (RuntimeException e) {
                // work around exceptions deep in Swing's combo box UI, e.g. on re-entrant updates while the editor/popup is updating
                log.log(Level.FINE, "Cannot select zoom level " + clampedZoomLevel, e);
            }
        } finally {
            updatingZoom = false;
        }
    }

    public Component getComponent() {
        return contentPane;
    }

    JPanel getMapViewPanel() {
        return mapViewPanel;
    }

    private void createUIComponents() {
        labelCopyrightText = createCopyrightLabel();
        comboBoxZoom = new JComboBox<>();
        comboBoxMap = new ItemComboBox<>() {
            public void setSelectedItem(Object anObject) {
                if (isSeparator(anObject)) {
                    return;
                }
                if (DOWNLOAD_MAP.equals(anObject)) {
                    Application.getInstance().getContext().getActionManager().run("show-maps");
                    return;
                }
                // only a user's pick redirects; restoring the last map at startup must not open the options
                if (anObject instanceof TileDownloadMap map && map.getKeyState() == MISSING && isUserInput()) {
                    APIKeyRegistry.getInstance().setPendingProviderFocus(map.getProviderId());
                    Application.getInstance().getContext().getActionManager().run("show-options");
                    return;
                }
                super.setSelectedItem(anObject);
            }
        };
        comboBoxTheme = new ItemComboBox<>() {
            public void setSelectedItem(Object anObject) {
                if (isSeparator(anObject)) {
                    return;
                }
                if (DOWNLOAD_THEME.equals(anObject)) {
                    Application.getInstance().getContext().getActionManager().run("show-themes");
                    return;
                }
                super.setSelectedItem(anObject);
            }
        };
    }

    private static JLabel createCopyrightLabel() {
        WrappingHtmlLabel label = new WrappingHtmlLabel();
        MouseAdapter linkHandler = new MouseAdapter() {
            public void mouseMoved(MouseEvent e) {
                label.setCursor(label.getLinkAt(e.getPoint()) != null ? Cursor.getPredefinedCursor(HAND_CURSOR) : null);
            }

            public void mouseClicked(MouseEvent e) {
                String link = label.getLinkAt(e.getPoint());
                if (link == null) {
                    return;
                }
                try {
                    // should be ExternalPrograms#startBrowser
                    browse(new URI(link));
                } catch (Exception ex) {
                    log.log(Level.WARNING, "Cannot open link " + link, ex);
                }
            }
        };
        label.addMouseListener(linkHandler);
        label.addMouseMotionListener(linkHandler);
        return label;
    }

    private static boolean isUserInput() {
        return EventQueue.getCurrentEvent() instanceof InputEvent;
    }

    static boolean isSeparator(Object item) {
        return item == SEPARATOR_TO_DOWNLOAD_MAP || item == SEPARATOR_TO_DOWNLOAD_THEME;
    }

    static class DescriptionKeySelectionManager implements JComboBox.KeySelectionManager {
        private final Object[] itemsToSkip;

        DescriptionKeySelectionManager(Object... itemsToSkip) {
            this.itemsToSkip = itemsToSkip;
        }

        private boolean isSkipped(Object item) {
            for (Object itemToSkip : itemsToSkip) {
                if (item == itemToSkip) {
                    return true;
                }
            }
            return false;
        }

        public int selectionForKey(char aKey, ComboBoxModel<?> model) {
            char lowerKey = Character.toLowerCase(aKey);
            int size = model.getSize();
            Object selectedItem = model.getSelectedItem();
            int startIndex = 0;
            for (int i = 0; i < size; i++) {
                if (model.getElementAt(i) == selectedItem) {
                    startIndex = i + 1;
                    break;
                }
            }

            for (int offset = 0; offset < size; offset++) {
                int index = (startIndex + offset) % size;
                Object item = model.getElementAt(index);
                if (!(item instanceof Item) || isSkipped(item)) {
                    continue;
                }
                String description = ((Item) item).description();
                if (description == null || description.isEmpty()) {
                    continue;
                }
                if (Character.toLowerCase(description.charAt(0)) == lowerKey) {
                    return index;
                }
            }
            return -1;
        }
    }

    /**
     * Method generated by IntelliJ IDEA GUI Designer
     * >>> IMPORTANT!! <<<
     * DO NOT edit this method OR call it in your code!
     *
     * @noinspection ALL
     */
    private void $$$setupUI$$$() {
        createUIComponents();
        contentPane = new JPanel();
        contentPane.setLayout(new GridLayoutManager(3, 1, new Insets(0, 0, 0, 0), -1, -1));
        final JPanel panel1 = new JPanel();
        panel1.setLayout(new GridLayoutManager(1, 6, new Insets(2, 2, 0, 4), -1, -1));
        contentPane.add(panel1, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_FIXED,
                new Dimension(0, -1), null, null, 0, false));
        final JLabel label1 = new JLabel();
        this.$$$loadLabelText$$$(label1, this.$$$getMessageFromBundle$$$("slash/navigation/converter/gui/RouteConverter", "map-colon"));
        panel1.add(label1,
                new GridConstraints(0, 2, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED,
                        GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        panel1.add(comboBoxMap, new GridConstraints(0, 3, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_HORIZONTAL,
                GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_FIXED, new Dimension(200, -1), null, null, 0, false));
        final JLabel label2 = new JLabel();
        this.$$$loadLabelText$$$(label2, this.$$$getMessageFromBundle$$$("slash/navigation/converter/gui/RouteConverter", "theme-colon"));
        panel1.add(label2,
                new GridConstraints(0, 4, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED,
                        GridConstraints.SIZEPOLICY_FIXED, null, null, null, 1, false));
        panel1.add(comboBoxTheme, new GridConstraints(0, 5, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_HORIZONTAL,
                GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JLabel label3 = new JLabel();
        this.$$$loadLabelText$$$(label3, this.$$$getMessageFromBundle$$$("slash/navigation/converter/gui/RouteConverter", "zoom-colon"));
        panel1.add(label3,
                new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED,
                        GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        comboBoxZoom.setFocusable(false);
        panel1.add(comboBoxZoom,
                new GridConstraints(0, 1, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED,
                        GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        mapViewPanel = new JPanel();
        mapViewPanel.setLayout(new GridLayoutManager(1, 1, new Insets(0, 0, 0, 0), -1, -1));
        contentPane.add(mapViewPanel, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        labelCopyrightText.setFocusable(false);
        Font labelCopyrightTextFont = this.$$$getFont$$$(null, -1, 7, labelCopyrightText.getFont());
        if (labelCopyrightTextFont != null) {
            labelCopyrightText.setFont(labelCopyrightTextFont);
        }
        labelCopyrightText.setText("");
        contentPane.add(labelCopyrightText, new GridConstraints(2, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_HORIZONTAL,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null,
                null, 0, false));
    }

    /**
     * @noinspection ALL
     */
    private Font $$$getFont$$$(String fontName, int style, int size, Font currentFont) {
        if (currentFont == null) {
            return null;
        }
        String resultName;
        if (fontName == null) {
            resultName = currentFont.getName();
        } else {
            Font testFont = new Font(fontName, Font.PLAIN, 10);
            if (testFont.canDisplay('a') && testFont.canDisplay('1')) {
                resultName = fontName;
            } else {
                resultName = currentFont.getName();
            }
        }
        Font font = new Font(resultName, style >= 0 ? style : currentFont.getStyle(), size >= 0 ? size : currentFont.getSize());
        boolean isMac = System.getProperty("os.name", "").toLowerCase(Locale.ENGLISH).startsWith("mac");
        Font fontWithFallback = isMac ? new Font(font.getFamily(), font.getStyle(), font.getSize()) :
                new StyleContext().getFont(font.getFamily(), font.getStyle(), font.getSize());
        return fontWithFallback instanceof FontUIResource ? fontWithFallback : new FontUIResource(fontWithFallback);
    }

    private static Method $$$cachedGetBundleMethod$$$ = null;

    /**
     * @noinspection ALL
     */
    private String $$$getMessageFromBundle$$$(String path, String key) {
        ResourceBundle bundle;
        try {
            Class<?> thisClass = this.getClass();
            if ($$$cachedGetBundleMethod$$$ == null) {
                Class<?> dynamicBundleClass = thisClass.getClassLoader().loadClass("com.intellij.DynamicBundle");
                $$$cachedGetBundleMethod$$$ = dynamicBundleClass.getMethod("getBundle", String.class, Class.class);
            }
            bundle = (ResourceBundle) $$$cachedGetBundleMethod$$$.invoke(null, path, thisClass);
        } catch (Exception e) {
            bundle = ResourceBundle.getBundle(path);
        }
        return bundle.getString(key);
    }

    /**
     * @noinspection ALL
     */
    private void $$$loadLabelText$$$(JLabel component, String text) {
        StringBuffer result = new StringBuffer();
        boolean haveMnemonic = false;
        char mnemonic = '\0';
        int mnemonicIndex = -1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '&') {
                i++;
                if (i == text.length()) {
                    break;
                }
                if (!haveMnemonic && text.charAt(i) != '&') {
                    haveMnemonic = true;
                    mnemonic = text.charAt(i);
                    mnemonicIndex = result.length();
                }
            }
            result.append(text.charAt(i));
        }
        component.setText(result.toString());
        if (haveMnemonic) {
            component.setDisplayedMnemonic(mnemonic);
            component.setDisplayedMnemonicIndex(mnemonicIndex);
        }
    }

    /**
     * @noinspection ALL
     */
    public JComponent $$$getRootComponent$$$() {
        return contentPane;
    }

}
