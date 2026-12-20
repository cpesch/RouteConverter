/*
    This file is part of BaseRouteConverter.

    BaseRouteConverter is free software; you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation; either version 2 of the License, or
    (at your option) any later version.

    BaseRouteConverter is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with BaseRouteConverter; if not, write to the Free Software
    Foundation, Inc., 51 Franklin St, Fifth Floor, Boston, MA  02110-1301  USA

    Copyright (C) 2007 Christian Pesch. All Rights Reserved.
*/

package slash.navigation.converter.gui.dialogs;

import com.intellij.uiDesigner.core.GridConstraints;
import com.intellij.uiDesigner.core.GridLayoutManager;
import com.intellij.uiDesigner.core.Spacer;
import slash.navigation.base.BaseNavigationPosition;
import slash.navigation.base.BaseRoute;
import slash.navigation.common.NavigationPosition;
import slash.navigation.common.UnitSystem;
import slash.navigation.converter.gui.BaseRouteConverter;
import slash.navigation.converter.gui.models.DoubleDocument;
import slash.navigation.converter.gui.models.IntegerDocument;
import slash.navigation.converter.gui.models.PositionsModel;
import slash.navigation.gui.Application;
import slash.navigation.gui.SimpleDialog;
import slash.navigation.gui.actions.DialogAction;

import javax.swing.*;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.lang.reflect.Method;
import java.text.MessageFormat;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;

import static java.awt.event.KeyEvent.VK_ESCAPE;
import static javax.swing.JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT;
import static javax.swing.KeyStroke.getKeyStroke;
import static javax.swing.SwingUtilities.invokeLater;
import static slash.common.io.Transfer.roundFraction;
import static slash.navigation.converter.gui.helpers.ExternalPrograms.startBrowserForDouglasPeucker;
import static slash.navigation.gui.helpers.JMenuHelper.setMnemonic;

/**
 * Dialog for selecting and deleting {@link BaseNavigationPosition}s from the current {@link BaseRoute}.
 *
 * @author Christian Pesch
 */

public class DeletePositionsDialog extends SimpleDialog {
    private JPanel contentPane;

    private JLabel labelSelection;
    private JTextField textFieldDistance;
    private JTextField textFieldOrder;
    private JTextField textFieldSignificance;
    private JTextField textFieldSpeed;
    private JButton buttonSelectByDistance;
    private JButton buttonSelectByOrder;
    private JButton buttonSelectBySignificance;
    private JButton buttonSelectBySpeed;
    private JButton buttonDeletePositions;
    private JButton buttonClearSelection;
    private JButton buttonHelp;
    private JCheckBox checkBoxShiftTimes;
    private JLabel labelDouglasPeucker;
    private JLabel labelDistanceUnit;
    private JLabel labelSpeedUnit;
    private final DoubleDocument distance;
    private final IntegerDocument order;
    private final DoubleDocument threshold;
    private final DoubleDocument speed;
    // EDT-confined: every read/write of this field happens on the EDT (button click,
    // close(), and the worker's invokeLater), so no volatile/synchronization is needed
    private SwingWorker<int[], Void> selectBySignificanceWorker;
    private UnitSystem displayedUnitSystem;
    private final ChangeListener unitSystemChangeListener;

    public DeletePositionsDialog() {
        super(BaseRouteConverter.getInstance().getFrame(), "delete-positions");
        setTitle(BaseRouteConverter.getBundle().getString("delete-positions-title"));
        setContentPane(contentPane);

        final BaseRouteConverter r = BaseRouteConverter.getInstance();

        labelDouglasPeucker.addMouseListener(new MouseAdapter() {
            public void mouseClicked(MouseEvent me) {
                startBrowserForDouglasPeucker(DeletePositionsDialog.this);
            }
        });

        setMnemonic(buttonSelectByDistance, "select-mnemonic");
        buttonSelectByDistance.addActionListener(new DialogAction(this) {
            public void run() {
                selectByDistance();
            }
        });

        setMnemonic(buttonSelectByOrder, "select-mnemonic");
        buttonSelectByOrder.addActionListener(new DialogAction(this) {
            public void run() {
                selectByOrder();
            }
        });

        setMnemonic(buttonSelectBySignificance, "select-mnemonic");
        buttonSelectBySignificance.addActionListener(new DialogAction(this) {
            public void run() {
                selectBySignificance();
            }
        });

        setMnemonic(buttonSelectBySpeed, "select-mnemonic");
        buttonSelectBySpeed.addActionListener(new DialogAction(this) {
            public void run() {
                selectBySpeed();
            }
        });

        setMnemonic(buttonClearSelection, "clear-selection-action-mnemonic");
        buttonClearSelection.addActionListener(new DialogAction(this) {
            public void run() {
                clearSelection();
            }
        });

        setMnemonic(buttonDeletePositions, "delete-selected-positions-mnemonic");
        buttonDeletePositions.addActionListener(new DialogAction(this) {
            public void run() {
                deletePositions();
            }
        });

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            public void windowClosing(WindowEvent e) {
                close();
            }
        });

        contentPane.registerKeyboardAction(new DialogAction(this) {
            public void run() {
                close();
            }
        }, getKeyStroke(VK_ESCAPE, 0), WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);

        displayedUnitSystem = r.getUnitSystemModel().getUnitSystem();

        distance = new DoubleDocument(roundFraction(displayedUnitSystem.shortDistanceToUnit(r.getSelectByDistancePreference()), 1));
        textFieldDistance.setDocument(distance);
        order = new IntegerDocument(r.getSelectByOrderPreference());
        textFieldOrder.setDocument(order);
        threshold = new DoubleDocument(roundFraction(displayedUnitSystem.shortDistanceToUnit(r.getSelectBySignificancePreference()), 1));
        textFieldSignificance.setDocument(threshold);
        speed = new DoubleDocument(roundFraction(displayedUnitSystem.speedToUnit(r.getSelectBySpeedPreference()), 1));
        textFieldSpeed.setDocument(speed);

        updateUnitLabels(displayedUnitSystem);
        r.getUnitSystemModel().addChangeListener(unitSystemChangeListener = new ChangeListener() {
            public void stateChanged(ChangeEvent e) {
                UnitSystem newUnitSystem = r.getUnitSystemModel().getUnitSystem();
                distance.setDouble(roundFraction(newUnitSystem.shortDistanceToUnit(
                        displayedUnitSystem.shortDistanceToDefault(distance.getDouble())), 1));
                threshold.setDouble(roundFraction(newUnitSystem.shortDistanceToUnit(
                        displayedUnitSystem.shortDistanceToDefault(threshold.getDouble())), 1));
                speed.setDouble(roundFraction(newUnitSystem.speedToUnit(
                        displayedUnitSystem.speedToDefault(speed.getDouble())), 1));
                updateUnitLabels(newUnitSystem);
                displayedUnitSystem = newUnitSystem;
            }
        });

        checkBoxShiftTimes.setSelected(r.getDeletePositionsShiftTimesPreference());

        final PositionsModel positionsModel = r.getConvertPanel().getPositionsModel();
        r.getConvertPanel().getPositionsView().getSelectionModel().addListSelectionListener(new ListSelectionListener() {
            public void valueChanged(ListSelectionEvent e) {
                if (e.getValueIsAdjusting()) {
                    return;
                }
                if (positionsModel.isContinousRangeOperation()) {
                    return;
                }
                handlePositionsUpdate();
            }
        });
        positionsModel.addTableModelListener(new TableModelListener() {
            public void tableChanged(TableModelEvent e) {
                if (positionsModel.isContinousRangeOperation()) {
                    return;
                }
                handlePositionsUpdate();
            }
        });

        handlePositionsUpdate();
    }

    private void handlePositionsUpdate() {
        int selectedRowCount = BaseRouteConverter.getInstance().getConvertPanel().getPositionsView().getSelectedRowCount();
        labelSelection.setText(MessageFormat.format(BaseRouteConverter.getBundle().getString("selected-positions"), selectedRowCount));

        boolean existsSelectedPosition = selectedRowCount > 0;
        buttonDeletePositions.setEnabled(existsSelectedPosition);
        buttonClearSelection.setEnabled(existsSelectedPosition);
    }

    private void updateUnitLabels(UnitSystem unitSystem) {
        ResourceBundle bundle = BaseRouteConverter.getBundle();
        labelDistanceUnit.setText(
                MessageFormat.format(bundle.getString("delete-select-by-distance-unit"), unitSystem.getShortDistanceName()));
        labelSpeedUnit.setText(MessageFormat.format(bundle.getString("delete-select-by-speed-unit"), unitSystem.getSpeedName()));
        labelDouglasPeucker.setText(
                MessageFormat.format(bundle.getString("delete-select-by-significance-unit"), unitSystem.getShortDistanceName()));
    }

    private void selectByDistance() {
        double distance = this.distance.getDouble();
        if (distance >= 0) {
            double distanceInMeters = displayedUnitSystem.shortDistanceToDefault(distance);
            int selectedRowCount = BaseRouteConverter.getInstance().selectPositionsWithinDistanceToPredecessor(distanceInMeters);
            labelSelection.setText(
                    MessageFormat.format(BaseRouteConverter.getBundle().getString("delete-select-by-distance-unit-result"),
                            selectedRowCount,
                            distance, displayedUnitSystem.getShortDistanceName()));
            savePreferences();
        }
    }

    private void selectByOrder() {
        int order = this.order.getInt();
        if (order >= 0) {
            int[] selectedRowCount = BaseRouteConverter.getInstance().selectAllButEveryNthPosition(order);
            labelSelection.setText(
                    MessageFormat.format(BaseRouteConverter.getBundle().getString("delete-select-by-order-result"), selectedRowCount[0],
                            selectedRowCount[1]));
            savePreferences();
        }
    }

    private void selectBySpeed() {
        double speed = this.speed.getDouble();
        if (speed >= 0) {
            double speedInKmh = displayedUnitSystem.speedToDefault(speed);
            int selectedRowCount = BaseRouteConverter.getInstance().selectPositionsWithSpeedBelowOrEqualTo(speedInKmh);
            labelSelection.setText(
                    MessageFormat.format(BaseRouteConverter.getBundle().getString("delete-select-by-speed-unit-result"), selectedRowCount,
                            speed, displayedUnitSystem.getSpeedName()));
            savePreferences();
        }
    }

    private void selectBySignificance() {
        if (selectBySignificanceWorker != null) {
            selectBySignificanceWorker.cancel(true);
            return;
        }

        final double threshold = this.threshold.getDouble();
        if (threshold < 0) {
            return;
        }
        savePreferences();
        final double thresholdInMeters = displayedUnitSystem.shortDistanceToDefault(threshold);
        final String thresholdUnitName = displayedUnitSystem.getShortDistanceName();

        final BaseRouteConverter r = BaseRouteConverter.getInstance();
        labelSelection.setText(BaseRouteConverter.getBundle().getString("delete-select-by-significance-running"));
        buttonSelectBySignificance.setText(BaseRouteConverter.getBundle().getString("cancel"));
        setMnemonic(buttonSelectBySignificance, "cancel-mnemonic");

        // snapshot the positions here, synchronously on the EDT, so the worker thread below
        // never reads the live, EDT-mutable position list itself: nothing else can run on the
        // EDT while this copy is taken, so it can't race with a structural mutation of the route
        final PositionsModel positionsModel = r.getConvertPanel().getPositionsModel();
        final List<NavigationPosition> positions = positionsModel.getPositions(0, positionsModel.getRowCount());

        selectBySignificanceWorker = new SwingWorker<int[], Void>() {
            protected int[] doInBackground() throws InterruptedException {
                return r.getConvertPanel().computeInsignificantPositions(thresholdInMeters, positions);
            }

            protected void done() {
                try {
                    int[] indices = get();
                    r.getConvertPanel().selectPositions(indices);
                    labelSelection.setText(
                            MessageFormat.format(BaseRouteConverter.getBundle().getString("delete-select-by-significance-unit-result"),
                                    indices.length, threshold, thresholdUnitName));
                } catch (CancellationException e) {
                    labelSelection.setText("");
                    // InterruptedException from get() would mean the EDT thread itself was
                    // interrupted while waiting, not that doInBackground() was cancelled -
                    // cancellation surfaces as CancellationException above. Swing never
                    // interrupts the EDT, so this is defensive rather than expected here.
                } catch (InterruptedException e) {
                    labelSelection.setText("");
                } catch (ExecutionException e) {
                    labelSelection.setText("");
                } finally {
                    selectBySignificanceWorker = null;
                    buttonSelectBySignificance.setText(BaseRouteConverter.getBundle().getString("select"));
                    setMnemonic(buttonSelectBySignificance, "select-mnemonic");
                }
            }
        };
        selectBySignificanceWorker.execute();
    }

    private void clearSelection() {
        BaseRouteConverter.getInstance().clearSelection();
        handlePositionsUpdate();
    }

    private void deletePositions() {
        if (checkBoxShiftTimes.isSelected()) {
            int[] selectedRows = BaseRouteConverter.getInstance().getConvertPanel().getPositionsView().getSelectedRows();
            BaseRouteConverter.getInstance().shiftTimesAfterPauses(selectedRows);
        }
        Application.getInstance().getContext().getActionManager().run("delete-position");
        handlePositionsUpdate();
    }

    private void savePreferences() {
        BaseRouteConverter r = BaseRouteConverter.getInstance();
        r.setSelectByDistancePreference(displayedUnitSystem.shortDistanceToDefault(distance.getDouble()));
        r.setSelectByOrderPreference(order.getInt());
        r.setSelectBySignificancePreference(displayedUnitSystem.shortDistanceToDefault(threshold.getDouble()));
        r.setSelectBySpeedPreference(displayedUnitSystem.speedToDefault(speed.getDouble()));
        r.setDeletePositionsShiftTimesPreference(checkBoxShiftTimes.isSelected());
    }

    private void close() {
        if (selectBySignificanceWorker != null) {
            selectBySignificanceWorker.cancel(true);
        }
        savePreferences();
        BaseRouteConverter.getInstance().getUnitSystemModel().removeChangeListener(unitSystemChangeListener);
        dispose();
    }

    {
// GUI initializer generated by IntelliJ IDEA GUI Designer
// >>> IMPORTANT!! <<<
// DO NOT EDIT OR ADD ANY CODE HERE!
        $$$setupUI$$$();
    }

    /**
     * Method generated by IntelliJ IDEA GUI Designer
     * >>> IMPORTANT!! <<<
     * DO NOT edit this method OR call it in your code!
     *
     * @noinspection ALL
     */
    private void $$$setupUI$$$() {
        contentPane = new JPanel();
        contentPane.setLayout(new GridLayoutManager(1, 1, new Insets(10, 10, 10, 10), -1, -1));
        final JPanel panel1 = new JPanel();
        panel1.setLayout(new GridLayoutManager(3, 1, new Insets(0, 0, 0, 0), -1, -1));
        contentPane.add(panel1, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        final JPanel panel2 = new JPanel();
        panel2.setLayout(new GridLayoutManager(9, 5, new Insets(0, 0, 10, 0), -1, -1));
        panel1.add(panel2, new GridConstraints(2, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        final JPanel panel3 = new JPanel();
        panel3.setLayout(new FlowLayout(FlowLayout.LEFT, 5, 5));
        panel2.add(panel3, new GridConstraints(2, 0, 1, 4, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        final JLabel label1 = new JLabel();
        this.$$$loadLabelText$$$(label1,
                this.$$$getMessageFromBundle$$$("slash/navigation/converter/gui/RouteConverter", "delete-select-by-order"));
        panel3.add(label1);
        textFieldOrder = new JTextField();
        textFieldOrder.setColumns(3);
        panel3.add(textFieldOrder);
        final JLabel label2 = new JLabel();
        this.$$$loadLabelText$$$(label2,
                this.$$$getMessageFromBundle$$$("slash/navigation/converter/gui/RouteConverter", "delete-select-by-order-meter"));
        panel3.add(label2);
        final JPanel panel4 = new JPanel();
        panel4.setLayout(new FlowLayout(FlowLayout.LEFT, 5, 5));
        panel2.add(panel4, new GridConstraints(0, 0, 1, 4, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        final JLabel label3 = new JLabel();
        this.$$$loadLabelText$$$(label3,
                this.$$$getMessageFromBundle$$$("slash/navigation/converter/gui/RouteConverter", "delete-select-by-distance"));
        panel4.add(label3);
        textFieldDistance = new JTextField();
        textFieldDistance.setColumns(5);
        panel4.add(textFieldDistance);
        labelDistanceUnit = new JLabel();
        labelDistanceUnit.setMaximumSize(new Dimension(-1, 14));
        this.$$$loadLabelText$$$(labelDistanceUnit,
                this.$$$getMessageFromBundle$$$("slash/navigation/converter/gui/RouteConverter", "delete-select-by-distance-unit"));
        panel4.add(labelDistanceUnit);
        buttonSelectByDistance = new JButton();
        this.$$$loadButtonText$$$(buttonSelectByDistance,
                this.$$$getMessageFromBundle$$$("slash/navigation/converter/gui/RouteConverter", "select"));
        panel2.add(buttonSelectByDistance, new GridConstraints(0, 4, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null,
                null, 0, false));
        buttonSelectByOrder = new JButton();
        this.$$$loadButtonText$$$(buttonSelectByOrder,
                this.$$$getMessageFromBundle$$$("slash/navigation/converter/gui/RouteConverter", "select"));
        panel2.add(buttonSelectByOrder, new GridConstraints(2, 4, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null,
                null, 0, false));
        final JPanel panel5 = new JPanel();
        panel5.setLayout(new GridLayoutManager(1, 1, new Insets(0, 0, 0, 0), 5, -1));
        panel2.add(panel5, new GridConstraints(1, 0, 1, 5, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, new Dimension(-1, 10), null, null, 0, false));
        final JSeparator separator1 = new JSeparator();
        panel5.add(separator1, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL,
                GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JPanel panel6 = new JPanel();
        panel6.setLayout(new GridLayoutManager(1, 1, new Insets(0, 0, 0, 0), 5, -1));
        panel2.add(panel6, new GridConstraints(3, 0, 1, 5, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, new Dimension(-1, 10), null, null, 0, false));
        final JSeparator separator2 = new JSeparator();
        panel6.add(separator2, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL,
                GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JPanel panel7 = new JPanel();
        panel7.setLayout(new FlowLayout(FlowLayout.LEFT, 5, 5));
        panel2.add(panel7, new GridConstraints(4, 0, 1, 4, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, null, null, null, 0, false));
        final JLabel label4 = new JLabel();
        this.$$$loadLabelText$$$(label4,
                this.$$$getMessageFromBundle$$$("slash/navigation/converter/gui/RouteConverter", "delete-select-by-speed"));
        panel7.add(label4);
        textFieldSpeed = new JTextField();
        textFieldSpeed.setColumns(5);
        panel7.add(textFieldSpeed);
        labelSpeedUnit = new JLabel();
        this.$$$loadLabelText$$$(labelSpeedUnit,
                this.$$$getMessageFromBundle$$$("slash/navigation/converter/gui/RouteConverter", "delete-select-by-speed-unit"));
        panel7.add(labelSpeedUnit);
        buttonSelectBySpeed = new JButton();
        this.$$$loadButtonText$$$(buttonSelectBySpeed,
                this.$$$getMessageFromBundle$$$("slash/navigation/converter/gui/RouteConverter", "select"));
        panel2.add(buttonSelectBySpeed, new GridConstraints(4, 4, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null,
                null, 0, false));
        final JPanel panel8 = new JPanel();
        panel8.setLayout(new GridLayoutManager(1, 1, new Insets(0, 0, 0, 0), 5, -1));
        panel2.add(panel8, new GridConstraints(5, 0, 1, 5, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, new Dimension(-1, 10), null, null, 0, false));
        final JSeparator separator3 = new JSeparator();
        panel8.add(separator3, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL,
                GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        final JPanel panel9 = new JPanel();
        panel9.setLayout(new FlowLayout(FlowLayout.LEFT, 5, 5));
        panel2.add(panel9, new GridConstraints(6, 0, 1, 4, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, new Dimension(-1, 60), null, null, 0, false));
        final JLabel label5 = new JLabel();
        this.$$$loadLabelText$$$(label5,
                this.$$$getMessageFromBundle$$$("slash/navigation/converter/gui/RouteConverter", "delete-select-by-significance"));
        panel9.add(label5);
        textFieldSignificance = new JTextField();
        textFieldSignificance.setColumns(3);
        panel9.add(textFieldSignificance);
        labelDouglasPeucker = new JLabel();
        this.$$$loadLabelText$$$(labelDouglasPeucker,
                this.$$$getMessageFromBundle$$$("slash/navigation/converter/gui/RouteConverter", "delete-select-by-significance-unit"));
        panel9.add(labelDouglasPeucker);
        buttonSelectBySignificance = new JButton();
        this.$$$loadButtonText$$$(buttonSelectBySignificance,
                this.$$$getMessageFromBundle$$$("slash/navigation/converter/gui/RouteConverter", "select"));
        panel2.add(buttonSelectBySignificance,
                new GridConstraints(6, 4, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL,
                        GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_FIXED, null,
                        null, null, 0, false));
        final JPanel panel10 = new JPanel();
        panel10.setLayout(new GridLayoutManager(1, 1, new Insets(0, 0, 0, 0), 5, -1));
        panel2.add(panel10, new GridConstraints(7, 0, 1, 5, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, new Dimension(-1, 10), null, null, 0, false));
        final JSeparator separator4 = new JSeparator();
        panel10.add(separator4, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL,
                GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_WANT_GROW, null, null, null, 0, false));
        buttonHelp = new JButton();
        buttonHelp.setText("?");
        panel2.add(buttonHelp,
                new GridConstraints(8, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED,
                        GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        buttonDeletePositions = new JButton();
        this.$$$loadButtonText$$$(buttonDeletePositions,
                this.$$$getMessageFromBundle$$$("slash/navigation/converter/gui/RouteConverter", "delete-selected-positions"));
        panel2.add(buttonDeletePositions, new GridConstraints(8, 1, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null,
                null, 0, false));
        checkBoxShiftTimes = new JCheckBox();
        this.$$$loadButtonText$$$(checkBoxShiftTimes,
                this.$$$getMessageFromBundle$$$("slash/navigation/converter/gui/RouteConverter", "delete-shift-times-checkbox"));
        panel2.add(checkBoxShiftTimes, new GridConstraints(8, 2, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null,
                null, 0, false));
        final Spacer spacer1 = new Spacer();
        panel2.add(spacer1, new GridConstraints(8, 3, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL,
                GridConstraints.SIZEPOLICY_WANT_GROW, 1, null, null, null, 0, false));
        buttonClearSelection = new JButton();
        this.$$$loadButtonText$$$(buttonClearSelection,
                this.$$$getMessageFromBundle$$$("slash/navigation/converter/gui/RouteConverter", "clear-selection-action"));
        panel2.add(buttonClearSelection, new GridConstraints(8, 4, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_HORIZONTAL,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null,
                null, 0, false));
        final JPanel panel11 = new JPanel();
        panel11.setLayout(new GridLayoutManager(1, 2, new Insets(0, 5, 0, 0), -1, -1));
        panel1.add(panel11, new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, new Dimension(-1, 20), null, null, 0, false));
        labelSelection = new JLabel();
        labelSelection.setText("-");
        panel11.add(labelSelection, new GridConstraints(0, 1, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE,
                GridConstraints.SIZEPOLICY_WANT_GROW, GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JLabel label6 = new JLabel();
        this.$$$loadLabelText$$$(label6, this.$$$getMessageFromBundle$$$("slash/navigation/converter/gui/RouteConverter", "selection"));
        panel11.add(label6,
                new GridConstraints(0, 0, 1, 1, GridConstraints.ANCHOR_WEST, GridConstraints.FILL_NONE, GridConstraints.SIZEPOLICY_FIXED,
                        GridConstraints.SIZEPOLICY_FIXED, null, null, null, 0, false));
        final JPanel panel12 = new JPanel();
        panel12.setLayout(new GridLayoutManager(1, 1, new Insets(0, 0, 0, 0), -1, -1));
        panel1.add(panel12, new GridConstraints(1, 0, 1, 1, GridConstraints.ANCHOR_CENTER, GridConstraints.FILL_BOTH,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW,
                GridConstraints.SIZEPOLICY_CAN_SHRINK | GridConstraints.SIZEPOLICY_CAN_GROW, new Dimension(-1, 10), null, null, 0, false));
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
    private void $$$loadButtonText$$$(AbstractButton component, String text) {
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
            component.setMnemonic(mnemonic);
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
