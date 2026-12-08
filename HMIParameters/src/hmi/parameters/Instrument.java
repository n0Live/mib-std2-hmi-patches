package hmi.parameters;

import de.vw.mib.view.internal.AbstractViewHandler;
import de.vw.mib.view.internal.CloneData;
import de.vw.mib.widgets.models.ListItemModel;

/** One selectable entry. Construct a new display for each tube and each clone. */
public interface Instrument {
    String id();

    /** Optional skin template to clone in place of the panel default. */
    interface WithTemplate extends Instrument {
        String templateId();
    }

    // The panel owns the list item and its widget tree. Calls are on the HMI thread.
    Display mount(CloneData data, ListItemModel template, AbstractViewHandler owner,
                  boolean sport, boolean master);

    interface Display {
        // Call the shared hold with the original receipt time, not the redraw time.
        void update(long now, ReadingHold readings);
    }

    /** Optional lifecycle of the centred entry. Only the master receives these notifications. */
    interface SelectionAware extends Display {
        void selected(boolean active);
    }
}
