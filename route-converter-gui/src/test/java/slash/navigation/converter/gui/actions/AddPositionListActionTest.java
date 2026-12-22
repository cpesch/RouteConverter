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

package slash.navigation.converter.gui.actions;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import slash.navigation.base.BaseRoute;
import slash.navigation.base.NavigationFormat;
import slash.navigation.converter.gui.models.CharacteristicsModel;
import slash.navigation.converter.gui.models.FormatAndRoutesModel;
import slash.navigation.gui.Application;
import slash.navigation.gui.SingleFrameApplication;

import java.lang.reflect.Field;
import java.util.ListResourceBundle;
import java.util.ResourceBundle;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static slash.navigation.base.RouteCharacteristics.Route;
import static slash.navigation.base.RouteCharacteristics.Track;

/**
 * Covers the fallback in {@link AddPositionListAction#run()}: with no position list selected yet,
 * {@link CharacteristicsModel#getSelectedCharacteristics()} returns null and the new list must still
 * be created, defaulting to {@link slash.navigation.base.RouteCharacteristics#Route}.
 */
public class AddPositionListActionTest {
    private static final ResourceBundle BUNDLE = new ListResourceBundle() {
        protected Object[][] getContents() {
            return new Object[][]{
                    {"new-positionlist-name", "New list {0}"},
            };
        }
    };

    private Application previousApplication;

    @BeforeEach
    public void setUp() throws Exception {
        previousApplication = getApplication();
        TestApplication application = new TestApplication();
        application.getContext().setBundle(BUNDLE);
        setApplication(application);
    }

    @AfterEach
    public void tearDown() throws Exception {
        setApplication(previousApplication);
    }

    @SuppressWarnings("unchecked")
    @Test
    public void fallsBackToRouteCharacteristicsWhenNoPositionListIsSelectedYet() {
        FormatAndRoutesModel formatAndRoutesModel = mock(FormatAndRoutesModel.class);
        NavigationFormat<BaseRoute<?, ?>> format = mock(NavigationFormat.class);
        BaseRoute<?, ?> route = mock(BaseRoute.class);
        when(formatAndRoutesModel.getFormat()).thenReturn(format);
        when(format.createRoute(eq(Route), anyString(), any())).thenReturn((BaseRoute) route);

        // no position list selected yet, so getRoute() is null and getSelectedCharacteristics() is null
        CharacteristicsModel characteristicsModel = new CharacteristicsModel();

        AddPositionListAction action = new AddPositionListAction(formatAndRoutesModel, characteristicsModel);
        action.run();

        verify(format).createRoute(eq(Route), anyString(), any());
        verify(formatAndRoutesModel).addPositionList(0, route);
        verify(formatAndRoutesModel).setSelectedItem(route);
    }

    @SuppressWarnings("unchecked")
    @Test
    public void usesTheSelectedCharacteristicsWhenAPositionListIsAlreadySelected() {
        FormatAndRoutesModel formatAndRoutesModel = mock(FormatAndRoutesModel.class);
        NavigationFormat<BaseRoute<?, ?>> format = mock(NavigationFormat.class);
        BaseRoute<?, ?> selectedRoute = mock(BaseRoute.class);
        BaseRoute<?, ?> newRoute = mock(BaseRoute.class);
        when(selectedRoute.getCharacteristics()).thenReturn(Track);
        when(formatAndRoutesModel.getFormat()).thenReturn(format);
        when(format.createRoute(eq(Track), anyString(), any())).thenReturn((BaseRoute) newRoute);

        CharacteristicsModel characteristicsModel = new CharacteristicsModel();
        characteristicsModel.setRoute(selectedRoute);

        AddPositionListAction action = new AddPositionListAction(formatAndRoutesModel, characteristicsModel);
        action.run();

        verify(format).createRoute(eq(Track), anyString(), any());
        verify(formatAndRoutesModel).setSelectedItem(newRoute);
    }

    private static Application getApplication() throws Exception {
        return (Application) getApplicationField().get(null);
    }

    private static void setApplication(Application application) throws Exception {
        getApplicationField().set(null, application);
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
