package ForecastCollector;

/** A DWD station near a device: position, height (m) and distance (m) from the device. */
public record DwdStation(int id, String name, double lat, double lon, double height, double distance) {}
