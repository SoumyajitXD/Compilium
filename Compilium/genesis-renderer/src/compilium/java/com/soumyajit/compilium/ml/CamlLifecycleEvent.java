package com.soumyajit.compilium.ml;

/**
 * Lifecycle events that CAML handles to prevent cross-session, cross-world,
 * or cross-shader state contamination.
 */
public enum CamlLifecycleEvent {
    STARTUP,
    WORLD_ENTER,
    WORLD_EXIT,
    DIMENSION_CHANGE,
    RESOURCE_RELOAD,
    SHADER_CHANGE,
    SERVER_START,
    SERVER_STOP,
    RESET
}
