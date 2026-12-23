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
package slash.navigation.converter.gui.panels;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import slash.navigation.base.BaseRoute;
import slash.navigation.base.NavigationFormat;
import slash.navigation.base.NavigationFormatRegistry;
import slash.navigation.base.RouteCharacteristics;
import slash.navigation.converter.gui.BaseRouteConverter;
import slash.navigation.converter.gui.dialogs.MaximumPositionCountDialog;
import slash.navigation.converter.gui.models.FormatAndRoutesModel;
import slash.navigation.converter.gui.models.RecentFormatsModel;
import slash.navigation.converter.gui.models.RecentUrlsModel;
import slash.navigation.converter.gui.models.UrlDocument;
import slash.navigation.gpx.Gpx11Format;
import slash.navigation.gpx.GpxPosition;
import slash.navigation.gpx.GpxRoute;
import slash.navigation.gui.helpers.DialogStrings;
import slash.navigation.gui.helpers.UIHelper;
import slash.navigation.itn.TomTom5RouteFormat;
import slash.navigation.itn.TomTomPosition;
import slash.navigation.itn.TomTomRoute;

import javax.swing.*;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.endsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Drives {@link FileOperations#saveFile} with a mocked panel: which saves ask before they overwrite a file,
 * which file is the opened one afterwards and when the position lists count as saved.
 */
public class FileOperationsSaveTest {
    private static final Preferences preferences = Preferences.userNodeForPackage(ConvertPanel.class);
    private static final List<String> WRITE_PATHS = List.of("writePathGpx11Format", "writePathTomTom5RouteFormat");

    @TempDir
    Path temporary;

    private final List<String> writePaths = new ArrayList<>();
    private final ConvertPanel panel = mock(ConvertPanel.class);
    private final FormatAndRoutesModel model = mock(FormatAndRoutesModel.class);
    private final UrlDocument urlModel = new UrlDocument();
    private MockedStatic<BaseRouteConverter> converter;
    private MockedStatic<ConvertPanel> convertPanel;
    private MockedStatic<UIHelper> uiHelper;
    private MockedStatic<DialogStrings> dialogStrings;

    @BeforeEach
    public void setUp() throws ReflectiveOperationException {
        // saving remembers the directory in the preferences of whoever runs the tests
        for (String key : WRITE_PATHS)
            writePaths.add(preferences.get(key, null));

        BaseRouteConverter application = mock(BaseRouteConverter.class);
        JFrame frame = mock(JFrame.class);
        when(application.getFrame()).thenReturn(frame);
        converter = mockStatic(BaseRouteConverter.class);
        converter.when(BaseRouteConverter::getInstance).thenReturn(application);
        convertPanel = mockStatic(ConvertPanel.class);
        convertPanel.when(() -> ConvertPanel.checkWriteFormat(any())).thenReturn(true);
        uiHelper = mockStatic(UIHelper.class);
        dialogStrings = mockStatic(DialogStrings.class);

        when(panel.getNavigationFormatRegistry()).thenReturn(new NavigationFormatRegistry());
        panel.formatAndRoutesModel = model;
        panel.recentFormatsModel = mock(RecentFormatsModel.class);
        setField("urlModel", urlModel);
        setField("recentUrlsModel", mock(RecentUrlsModel.class));
    }

    @AfterEach
    public void tearDown() {
        dialogStrings.close();
        uiHelper.close();
        convertPanel.close();
        converter.close();
        for (int i = 0; i < WRITE_PATHS.size(); i++) {
            if (writePaths.get(i) != null)
                preferences.put(WRITE_PATHS.get(i), writePaths.get(i));
            else
                preferences.remove(WRITE_PATHS.get(i));
        }
    }

    // a mock does not run the initializers of the final fields
    private void setField(String name, Object value) throws ReflectiveOperationException {
        Field field = ConvertPanel.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(panel, value);
    }

    private File existing(String name) throws IOException {
        return Files.writeString(temporary.resolve(name), "before").toFile();
    }

    private void open(File file, BaseRoute<?, ?> route) {
        urlModel.setString(file.getPath());
        when(model.getSelectedRoute()).thenAnswer(invocation -> route);
        when(model.getRoutes()).thenAnswer(invocation -> List.of(route));
    }

    private static GpxRoute gpxRoute() {
        return new GpxRoute(new Gpx11Format(), RouteCharacteristics.Route, "route", null,
                new ArrayList<>(List.of(new GpxPosition(10.0, 53.5, null, null, null, "a"))));
    }

    private void save(File file, NavigationFormat<?> format, boolean exportSelectedRoute, boolean confirmOverwrite) {
        new FileOperations(panel).saveFile(file, format, exportSelectedRoute, confirmOverwrite, false);
    }

    @Test
    public void saveWritesToTheOpenedFileWithoutAsking() throws IOException {
        File opened = existing("route.gpx");
        open(opened, gpxRoute());

        save(opened, new Gpx11Format(), false, false);

        verify(panel, never()).confirmOverwrite(anyString());
        verify(model).setModified(false);
        assertTrue(Files.readString(opened.toPath()).contains("<gpx"));
        assertEquals(opened.getPath(), urlModel.getString());
    }

    @Test
    public void saveAsksBeforeItOverwritesTheFileNextToTheZipArchive() throws IOException {
        File archive = existing("route.zip");
        File neighbour = existing("route.gpx");
        open(archive, gpxRoute());
        when(panel.confirmOverwrite(anyString())).thenReturn(true); // true: do not overwrite

        save(archive, new Gpx11Format(), false, false);

        verify(panel).confirmOverwrite(endsWith("route.gpx"));
        verify(model, never()).setModified(anyBoolean());
        assertEquals("before", Files.readString(neighbour.toPath()));
        assertEquals(archive.getPath(), urlModel.getString());
    }

    @Test
    public void theFileNextToTheZipArchiveBecomesTheOpenedOne() throws IOException {
        File archive = existing("route.zip");
        File neighbour = existing("route.gpx");
        open(archive, gpxRoute());

        save(archive, new Gpx11Format(), false, false);
        verify(panel).confirmOverwrite(endsWith("route.gpx"));
        assertEquals("before", Files.readString(archive.toPath()));
        assertTrue(Files.readString(neighbour.toPath()).contains("<gpx"));
        assertTrue(urlModel.getString().endsWith("route.gpx"));

        // the next save goes there without asking again
        save(new File(urlModel.getString()), new Gpx11Format(), false, false);
        verify(panel).confirmOverwrite(anyString());
    }

    @Test
    public void anExportKeepsTheOpenedFileAndItsUnsavedChanges() throws IOException {
        File opened = existing("route.gpx");
        File exported = temporary.resolve("export.gpx").toFile();
        open(opened, gpxRoute());

        save(exported, new Gpx11Format(), true, true);

        assertTrue(exported.exists());
        verify(model, never()).setModified(anyBoolean());
        assertEquals(opened.getPath(), urlModel.getString());
    }

    @Test
    public void aSaveSplitIntoSeveralFilesAsksBeforeItOverwritesOneOfThem() throws IOException {
        TomTom5RouteFormat format = new TomTom5RouteFormat();
        List<TomTomPosition> positions = new ArrayList<>();
        for (int i = 0; i <= format.getMaximumPositionCount(); i++)
            positions.add(new TomTomPosition(10.0 + i / 100.0, 53.5, null, null, null, "p" + i));
        File opened = existing("route.itn");
        open(opened, new TomTomRoute(format, RouteCharacteristics.Route, "route", positions));

        try (MockedConstruction<MaximumPositionCountDialog> ignored = mockConstruction(MaximumPositionCountDialog.class,
                (dialog, context) -> when(dialog.getResult()).thenReturn(MaximumPositionCountDialog.Result.Split))) {
            save(opened, format, false, false);
            verify(panel, never()).confirmOverwrite(anyString());
            assertEquals("before", Files.readString(opened.toPath()));

            when(panel.confirmOverwrite(anyString())).thenReturn(true);
            save(opened, format, false, false);
            verify(panel).confirmOverwrite(anyString());
        }
        // the parts are not the opened file
        assertEquals(opened.getPath(), urlModel.getString());
    }
}
