package hmi.parameters;

/** Supplies selectable instruments to the supported HMI screens. */
public interface InstrumentProvider {
    String SPORT = "sport";
    String OFFROAD = "offroad";
    String DRIVE_MODE_OFFROAD = "drive-mode-offroad";

    /**
     * Called on the HMI thread when a panel opens. Return null or an empty
     * array for unsupported screens. Keep this callback and the constructor short.
     */
    Instrument[] instrumentsFor(String screen);
}
