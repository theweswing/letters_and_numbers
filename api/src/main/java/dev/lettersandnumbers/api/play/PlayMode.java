package dev.lettersandnumbers.api.play;

/**
 * {@code letter_play.mode} / {@code number_play.mode}. Archive plays never advance a streak
 * (docs/00-OVERVIEW.md §2.3) — M2 only ever writes {@code DAILY}; {@code ARCHIVE} lands with the
 * archive milestone (M6).
 */
public enum PlayMode {
  DAILY,
  ARCHIVE
}
