package com.archess.android.game;

import com.archess.engine.ChessGame;

/**
 * Single shared {@link ChessGame} source of truth synchronized seamlessly between
 * Normal 3D Chess mode and Google ARCore Hologram Floor Chess mode.
 */
public final class SharedChessSession {

    private static final ChessGame INSTANCE = new ChessGame();

    private SharedChessSession() {
    }

    public static ChessGame getGame() {
        return INSTANCE;
    }
}
