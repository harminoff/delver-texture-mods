package hddelver;

import harminoff.modtools.FilePicker;
import harminoff.modtools.ToolWindow;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The preset kept with each look, chosen whenever the look is; and presets that come as a file. A Mod Tools window
 * (tools\modtools.json).
 */
public final class LooksWindow extends ToolWindow {
    private static final String NONE = "None";

    public LooksWindow() {
        super("Presets for looks");
    }

    @Override
    protected void build() {
        about("A preset kept with a Look is chosen whenever you choose that Look. None leaves the settings as they are.");
        SettingsStore store = Main.running.settingsMenu.store();
        if (store == null) {
            text("Delver HD's settings could not be read, so there are no presets. The log says why.").bad();
            return;
        }
        List<LookChoice.Pack> packs = LookChoice.packs();
        LookChoice.Pack look = LookChoice.current(packs);
        heading("Which preset comes with it");
        row(store, null, look == null);
        for (LookChoice.Pack each : packs) row(store, each, each == look);

        heading("Presets sent as a file");
        button("Add a preset from a file", this::pick).hint("A .hdpreset file. It joins your own presets, under the file's name.");
        text("Your own presets are files too, in the folder " + SettingsStore.PRESETS + " in your user folder: send one to share it.").dim();
    }

    private void row(final SettingsStore store, final LookChoice.Pack pack, final boolean current) {
        final List<String> names = new ArrayList<String>();
        names.add(NONE);
        names.addAll(store.setupNames());
        String tied = LookChoice.tiedSetup(pack);
        int at = 0;
        for (int i = 1; tied != null && i < names.size(); i++) if (names.get(i).equalsIgnoreCase(tied)) at = i;
        if (tied != null && at == 0) {
            at = names.size();
            names.add(tied + " (gone)");
        }
        final int was = at;
        choice((pack == null ? "Delver's own" : pack.name) + (current ? " (in use)" : ""), names, at, chosen -> {
            if (chosen == was && names.get(chosen).endsWith(" (gone)")) return;
            String preset = chosen == 0 ? null : names.get(chosen);
            LookChoice.tie(pack, preset);
            if (preset == null || !current) return;
            // The look shows now, so its preset does too.
            Map<String, Double> values = store.setup(preset);
            String problem = values == null ? "it could not be read" : store.apply(values);
            if (problem == null) SettingsStore.remember("setup", preset);
            say(problem == null ? preset + " is chosen now, as this Look is in use." : preset + " could not be used: " + problem + ".");
        }).hint((pack == null ? "Delver's own textures" : pack.name) + ": the preset chosen along with it." + (current ? " This Look is in use, so the preset is used at once." : ""));
    }

    private void pick() {
        FilePicker.file("Choose a preset file", "hdpreset", "txt").remember("hddelver.presets")
                .place(SettingsStore.PRESETS, SettingsStore.presetFolder()).then(this::take).open();
    }

    private void take(File file) {
        final SettingsStore store = Main.running.settingsMenu.store();
        try {
            if (file.length() > 100000) throw new Exception("not a preset");
            final Map<String, Double> values = store.fromText(new String(Files.readAllBytes(file.toPath()), "UTF-8").replaceAll("(?m)^#.*$", ""));
            if (values.isEmpty()) {
                say(file.getName() + " has no Delver HD settings in it.");
                return;
            }
            final String name = SettingsStore.safeName(file.getName().replaceFirst("\\.[A-Za-z]+$", ""));
            if (name.isEmpty() || store.builtIn(name)) {
                say("Delver HD has a preset called " + name + " itself: give the file another name first.");
            } else if (SettingsStore.saved(name)) {
                ask("You have a preset called " + name + " already. Replace it?", "Replace it", () -> keep(store, name, values));
            } else {
                keep(store, name, values);
            }
        } catch (Exception problem) {
            say(file.getName() + " could not be read.");
        }
    }

    private void keep(SettingsStore store, String name, Map<String, Double> values) {
        try {
            say(store.save(name, values) + " is among your presets now.");
        } catch (Exception problem) {
            say("Not kept: " + problem.getMessage() + ".");
        }
        rebuild();
    }
}
