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
package slash.navigation.converter.gui.helpers;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import slash.navigation.converter.gui.actions.ToggleOverlayAction;
import slash.navigation.gui.Application;
import slash.navigation.gui.SingleFrameApplication;
import slash.navigation.maps.item.ItemTableModel;
import slash.navigation.maps.tileserver.TileServer;

import javax.swing.*;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.ListResourceBundle;

import static java.util.Comparator.comparing;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class OverlaysMenuTest {
    private final JMenu menu = new JMenu();
    private final ItemTableModel<TileServer> availableOverlaysModel = new ItemTableModel<>(1, comparing(TileServer::id));
    private final ItemTableModel<TileServer> appliedOverlaysModel = new ItemTableModel<>(1);
    private Application previousApplication;

    @BeforeEach
    public void setUp() throws Exception {
        previousApplication = (Application) getApplicationField().get(null);
        Application application = new TestApplication();
        application.getContext().setBundle(new ListResourceBundle() {
            protected Object[][] getContents() {
                return new Object[0][];
            }
        });
        getApplicationField().set(null, application);

        new OverlaysMenu(menu, availableOverlaysModel, appliedOverlaysModel);
    }

    @AfterEach
    public void tearDown() throws Exception {
        getApplicationField().set(null, previousApplication);
    }

    @Test
    public void testEntriesFollowTheSortedModel() {
        for (String id : List.of("C", "A", "D", "B"))
            availableOverlaysModel.addOrUpdateItem(overlay(id));

        assertEquals(List.of("A", "B", "C", "D"), menuTexts());
    }

    @Test
    public void testAppliedOverlayIsCheckedAtItsSortedPosition() {
        for (String id : List.of("C", "A", "B"))
            availableOverlaysModel.addOrUpdateItem(overlay(id));

        appliedOverlaysModel.addOrUpdateItem(overlay("C"));

        assertFalse(menu.getItem(0).isSelected());
        assertFalse(menu.getItem(1).isSelected());
        assertTrue(menu.getItem(2).isSelected());
    }

    @Test
    public void testClickTogglesTheOverlayOfTheEntry() {
        for (String id : List.of("C", "A", "B"))
            availableOverlaysModel.addOrUpdateItem(overlay(id));

        ((ToggleOverlayAction) menu.getItem(0).getAction()).run();

        assertEquals(List.of(overlay("A")), appliedOverlaysModel.getItems());
    }

    private static TileServer overlay(String id) {
        return new TileServer(id, id + " description", "https://#{host}/#{zoom}/#{tilex}/#{tiley}.png", null,
                List.of(id + ".example"), true, 1, 18, "copyright", "copyright");
    }

    private List<String> menuTexts() {
        List<String> result = new ArrayList<>();
        for (int i = 0; i < menu.getItemCount(); i++)
            result.add(menu.getItem(i).getText());
        return result;
    }

    private static Field getApplicationField() throws Exception {
        Field field = Application.class.getDeclaredField("application");
        field.setAccessible(true);
        return field;
    }

    private static class TestApplication extends SingleFrameApplication {
        protected void startup() {
        }
    }
}
