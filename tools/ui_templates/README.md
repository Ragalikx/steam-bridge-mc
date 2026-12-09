Thin per-version screens for the shared `steambridge.ui` models live in each adapter.
Logic, layout and texts are in `runtime/src/main/java/steambridge/ui`; adapters only
implement `UiCanvas`, map `UiButton`s to native buttons and forward ticks, clicks and scroll.
