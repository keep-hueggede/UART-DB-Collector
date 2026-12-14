package Repository;

import Model.Sensor.SensorType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class Test_Downsample {

    private static long[] times(int n) {
        long[] t = new long[n];
        for (int i = 0; i < n; i++) t[i] = i * 60_000L;
        return t;
    }

    @Test
    public void coversTheWholeRangeIncludingTheNewestValues() {
        int n = 1440;
        double[] v = new double[n];
        for (int i = 0; i < n; i++) v[i] = i;
        List<double[]> out = MeasurementRepository.downsample(times(n), v, 100, SensorType.TEMPERATURE);
        assertTrue(out.size() <= 100 && out.size() >= 95);
        assertTrue(out.get(out.size() - 1)[0] > (n - 20) * 60_000L, "last bucket is at the end of the range");
        assertTrue(out.get(out.size() - 1)[1] > n - 20);
    }

    @Test
    public void shortSeriesPassUnchanged() {
        List<double[]> out = MeasurementRepository.downsample(times(3), new double[]{1, 2, 3}, 100, SensorType.TEMPERATURE);
        assertEquals(3, out.size());
        assertEquals(2.0, out.get(1)[1]);
    }

    @Test
    public void rainIsSummedAndDirectionAveragedOnTheCircle() {
        double[] rain = new double[100];
        java.util.Arrays.fill(rain, 0.1);
        double total = MeasurementRepository.downsample(times(100), rain, 10, SensorType.RAIN)
                .stream().mapToDouble(p -> p[1]).sum();
        assertEquals(10.0, total, 1e-9);

        double[] dir = new double[100];
        for (int i = 0; i < 100; i++) dir[i] = i % 2 == 0 ? 350 : 10;
        double d = MeasurementRepository.downsample(times(100), dir, 1, SensorType.WIND_DIRECTION).get(0)[1];
        assertTrue(d < 1 || d > 359, "mean of 350 and 10 is north, got " + d);
    }
}
