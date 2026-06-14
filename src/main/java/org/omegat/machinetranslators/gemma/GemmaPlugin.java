package org.omegat.machinetranslators.gemma;

import org.omegat.core.Core;

public final class GemmaPlugin {

    private GemmaPlugin() {
    }

    public static void loadPlugins() {
        Core.registerMachineTranslationClass(GemmaTranslate.class);
    }

    public static void unloadPlugins() {
    }
}
