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

    Copyright (C) 2027 Christian Pesch. All Rights Reserved.
*/

package slash.navigation.lnm;

import slash.common.helpers.JAXBHelper;
import slash.navigation.lnm.binding.LittleNavmap;
import slash.navigation.lnm.binding.ObjectFactory;

import jakarta.xml.bind.JAXBException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

import static slash.common.helpers.JAXBHelper.newContext;

/**
 * Marshals and unmarshals Little Navmap flight plans.
 *
 * @author Christian Pesch
 */

class LittleNavmapUtil {
    private LittleNavmapUtil() {
    }

    static LittleNavmap unmarshal(InputStream in) throws IOException {
        try {
            return (LittleNavmap) JAXBHelper.newUnmarshaller(newContext(ObjectFactory.class)).unmarshal(in);
        } catch (ClassCastException | JAXBException e) {
            throw new IOException("Parse error: " + e, e);
        }
    }

    static void marshal(LittleNavmap littleNavmap, OutputStream out) throws IOException {
        try (out) {
            JAXBHelper.newMarshaller(newContext(ObjectFactory.class)).marshal(littleNavmap, out);
        } catch (JAXBException e) {
            throw new IOException("Cannot marshall " + littleNavmap + ": " + e, e);
        }
    }
}
