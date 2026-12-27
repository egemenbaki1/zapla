package com.zapla.tv;

import androidx.media3.common.C;
import androidx.media3.common.ForwardingPlayer;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;

/**
 * The player as the on-screen controls see it: when a video has neither a sound track nor subtitles, track choosing
 * is hidden. Media3 shows the settings menu's "Audio" row whenever track choosing is possible; on such a video it opens
 * an empty, invisible list that holds the remote's focus until Back.
 */
@UnstableApi
final class NoEmptyTracks extends ForwardingPlayer {
    NoEmptyTracks(Player p) { super(p); }

    /** Tracks are known, and none of them is sound or text: nothing to choose. */
    static boolean nothingToChoose(Tracks t) {
        return nothingToChoose(!t.isEmpty(), t.containsType(C.TRACK_TYPE_AUDIO), t.containsType(C.TRACK_TYPE_TEXT));
    }

    static boolean nothingToChoose(boolean known, boolean sound, boolean text) { return known && !sound && !text; }

    private boolean hide() { return nothingToChoose(getCurrentTracks()); }

    @Override public boolean isCommandAvailable(int command) {
        return command == COMMAND_SET_TRACK_SELECTION_PARAMETERS && hide() ? false : super.isCommandAvailable(command);
    }

    @Override public Commands getAvailableCommands() {
        Commands c = super.getAvailableCommands();
        return hide() ? c.buildUpon().remove(COMMAND_SET_TRACK_SELECTION_PARAMETERS).build() : c;
    }
}
