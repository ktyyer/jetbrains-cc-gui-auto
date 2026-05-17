package com.github.claudecodegui.bundle;

/**
 * Conflict resolution policy used when extracting an auto-cli bundle into a
 * pre-existing target file (typically {@code ~/.claude/...} that the user may
 * have customized).
 *
 * <p>The policy mirrors the auto-cli {@code install.js} behavior:
 * <ul>
 *   <li>{@link #BACKUP} — rename the existing file to {@code <name>.backup.<ts>}
 *       then overwrite with the bundled copy. Default for first-run installs.</li>
 *   <li>{@link #SKIP} — leave the existing file untouched. Useful when the user
 *       has explicitly customized auto-cli locally.</li>
 *   <li>{@link #OVERWRITE} — overwrite without backup. Reserved for explicit
 *       "reset to bundled" actions.</li>
 * </ul>
 */
public enum AutoCliInstallPolicy {
    BACKUP,
    SKIP,
    OVERWRITE
}
