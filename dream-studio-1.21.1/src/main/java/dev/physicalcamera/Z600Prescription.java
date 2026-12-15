package dev.physicalcamera;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/** Sequential reconstruction of the Z 600 f/4 and its in-path 1.4x converter. */
final class Z600Prescription {
    private static final String RESOURCE = "/assets/physical_camera/optics/nikon-z600-tc-reconstruction.csv";
    private static final double SENSOR_MM = 444;
    static final double FRONT_RADIUS_MM = 77;
    private static final double MIN_FOCUS_METRES = 4.3;
    private static final double[] SPHERICAL = {};
    private static final Train[] TRAINS = read();

    private record SurfaceRow(double vertex, double curvature, double nd, double dispersion, double focusRatio) {
        double index(double wavelengthNm) {
            double wavelength = wavelengthNm*.001;
            return nd+dispersion*(1/(wavelength*wavelength)-1/(.58756*.58756));
        }
    }

    private record Train(SurfaceRow[] rows, double[] green, int stop) {
        Train(ArrayList<SurfaceRow> rows, int stop) {
            this(rows.toArray(SurfaceRow[]::new),rows.stream().mapToDouble(row -> row.index(550)).toArray(),stop);
        }

        Matrix matrix(double shift, int end) {
            double a = 1, b = 0, c = 0, d = 1, before = 1;
            for (int i = 0; i <= end; i++) {
                var row = rows[i];
                double after = green[i];
                double power = (after-before)*row.curvature;
                c -= power*a;
                d -= power*b;
                if (i == end) break;
                double gap = position(rows[i+1],shift)-position(row,shift);
                a += gap*c/after;
                b += gap*d/after;
                before = after;
            }
            return new Matrix(a,b,c,d);
        }
    }

    private record Matrix(double a, double b, double c, double d) {}

    record Layout(Train train, double shift, double sensorZ, double focal, double stopRadius)
            implements PhysicalZoomImaging.Layout {
        @Override public int stopIndex() { return train.stop; }

        @Override public SequentialLens.Surface[] surfaces(double wavelength) {
            var surfaces = new SequentialLens.Surface[train.rows.length];
            for (int i = 0; i < surfaces.length; i++) {
                var row = train.rows[i];
                surfaces[i] = new SequentialLens.Surface(position(row,shift),row.curvature,1,SPHERICAL,row.index(wavelength));
            }
            return surfaces;
        }
    }

    static Layout at(double mark, double focusMetres, double aperture) {
        var lens = ZoomLens.Z600_TC;
        boolean converter = lens.converterEngaged(mark);
        double focalMark = converter ? 840 : 600;
        var train = TRAINS[converter ? 1 : 0];
        int last = train.rows.length-1;
        double clampedFocus = Math.max(MIN_FOCUS_METRES,focusMetres);
        double inverseMm = 1/(clampedFocus*1000-SENSOR_MM);
        double back = SENSOR_MM-train.rows[last].vertex;
        // Solve the reconstructed internal focus cam while keeping the image plane fixed.
        double low = -1, high = 24;
        for (int i = 0; i < 30; i++) {
            double shift = (low+high)*.5;
            var matrix = train.matrix(shift,last);
            double error = (matrix.a+matrix.b*inverseMm)+back*(matrix.c+matrix.d*inverseMm);
            if (error > 0) low = shift;
            else high = shift;
        }
        double shift = (low+high)*.5;
        // Both modes share the physical iris and a 150 mm entrance pupil at full aperture.
        double pupil = Math.abs(train.matrix(0,train.stop).a)*75*lens.wideOpen(focalMark)/aperture;
        var layout = new Layout(train,shift,SENSOR_MM,lens.projectionFocal(focalMark,clampedFocus),pupil);
        double trim = PhysicalZoomImaging.focusTrim(layout,1/clampedFocus,FRONT_RADIUS_MM,.35);
        return new Layout(train,shift,SENSOR_MM+trim,layout.focal,pupil);
    }

    private static double position(SurfaceRow row, double shift) {
        return Math.fma(row.focusRatio,shift,row.vertex);
    }

    private static Train[] read() {
        var stream = Z600Prescription.class.getResourceAsStream(RESOURCE);
        if (stream == null) throw new IllegalStateException("Missing Z 600 TC reconstruction");
        var nativeRows = new ArrayList<SurfaceRow>();
        var converterRows = new ArrayList<SurfaceRow>();
        int stop = -1;
        try (var reader = new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] parts = line.split(",");
                if (parts.length != 6) throw new IOException("Invalid optical surface: "+line);
                double nd = Double.parseDouble(parts[3]), abbe = Double.parseDouble(parts[4]);
                double dispersion = abbe == 0 ? 0 : (nd-1)/abbe/(1/(.48613*.48613)-1/(.65627*.65627));
                var row = new SurfaceRow(Double.parseDouble(parts[1]),Double.parseDouble(parts[2]),nd,dispersion,
                        Double.parseDouble(parts[5]));
                switch (parts[0]) {
                    case "S" -> stop = converterRows.size();
                    case "L", "T" -> {}
                    default -> throw new IOException("Unknown optical surface mode: "+line);
                }
                if (!parts[0].equals("T")) nativeRows.add(row);
                converterRows.add(row);
            }
            if (nativeRows.size() != 36 || converterRows.size() != 47 || stop != 14) {
                throw new IOException("Incomplete Z 600 TC optical train");
            }
            return new Train[]{new Train(nativeRows,stop),new Train(converterRows,stop)};
        } catch (IOException | NumberFormatException failure) {
            throw new IllegalStateException("Could not read the Z 600 TC optical train",failure);
        }
    }

    private Z600Prescription() {}
}