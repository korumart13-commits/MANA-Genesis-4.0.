package com.mana.controlcenter;

import android.content.Intent;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * User-addable Quick Settings shortcut. It opens MANA Control Center;
 * it is not a fake radio toggle and never changes Android tile state.
 */
public final class ManaControlCenterTileService extends TileService {
    @Override
    public void onStartListening() {
        super.onStartListening();
        Tile tile = getQsTile();
        if (tile != null) {
            tile.setLabel("MANA");
            tile.setSubtitle("Открыть центр управления");
            tile.setState(Tile.STATE_INACTIVE);
            tile.updateTile();
        }
    }

    @Override
    public void onClick() {
        super.onClick();
        unlockAndRun(() -> {
            Intent intent = new Intent(this, ManaControlCenterActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivityAndCollapse(intent);
        });
    }
}
