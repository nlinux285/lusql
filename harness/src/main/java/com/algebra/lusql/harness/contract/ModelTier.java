package com.algebra.lusql.harness.contract;

import java.util.Locale;

/** The three model sizes of the plan. Which real model each one means is decided in Phase 3. */
public enum ModelTier {
    STRONG, MID, LIGHT;

    /** Reads "strong", "mid" or "light" (any letter case). */
    public static ModelTier parse(String text) {
        for (ModelTier tier : values()) {
            if (tier.name().equals(text.strip().toUpperCase(Locale.ROOT))) {
                return tier;
            }
        }
        throw new ContractException("model tier must be strong, mid or light, but was '" + text + "'");
    }

    public String label() {
        return name().toLowerCase(Locale.ROOT);
    }
}
