package com.archess.android.ui;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import com.archess.android.R;
import com.archess.android.arcore.ArBoardTransform.BoardSize;
import com.archess.android.arcore.ArChessGlRenderer;
import com.archess.android.arcore.ArChessGlRenderer.BoardPlacementState;
import com.archess.android.arcore.ArCoreHandFrameFeeder;
import com.archess.android.arcore.ArVirtualCursorOverlayView;
import com.archess.android.game.SharedChessSession;
import com.archess.android.hand.CursorStateTracker;
import com.archess.android.hand.CursorStateTracker.TrackingStatus;
import com.archess.engine.ChessGame;
import com.archess.engine.ChessPiece;
import com.archess.engine.ChessPiece.Type;
import com.archess.engine.GameState;
import com.archess.handtracking.GestureState;
import com.archess.handtracking.HandTrackingResult;
import com.archess.handtracking.HandTrackingResult.HandStatus;
import com.google.ar.core.ArCoreApk;
import com.google.ar.core.Config;
import com.google.ar.core.Session;
import com.google.ar.core.exceptions.CameraNotAvailableException;
import com.google.ar.core.exceptions.UnavailableApkTooOldException;
import com.google.ar.core.exceptions.UnavailableArcoreNotInstalledException;
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException;
import com.google.ar.core.exceptions.UnavailableSdkTooOldException;
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException;
import java.util.List;
import java.util.Locale;

/**
 * Full-screen Google ARCore real-world floor hologram chess Activity.
 * Shares {@link SharedChessSession#getGame()} seamlessly with {@link GameActivity}.
 */
public class ArFloorChessActivity extends AppCompatActivity
        implements ArChessGlRenderer.RendererListener, ArCoreHandFrameFeeder.Listener {

    public static final String EXTRA_LAUNCHED_FROM_NORMAL = "launched_from_normal";

    private GLSurfaceView glSurfaceView;
    private ArVirtualCursorOverlayView virtualCursorOverlay;
    private TextView tvTurnStatus;
    private TextView tvTrackingBadge;
    private TextView tvInteractionStatus;
    private TextView tvLastMove;
    private TextView tvInstructionBanner;
    private Button btnArSize;
    private Button btnArInputMode;
    private Button btnArDepth;

    private ArChessGlRenderer glRenderer;
    private ArCoreHandFrameFeeder handFeeder;
    private Session arSession;
    private boolean arInstallRequested = false;
    private boolean fingerMouseActive = false;
    private boolean virtualButtonDown = false;
    private boolean launchedFromNormalMode = false;

    private ActivityResultLauncher<String> cameraPermissionLauncher;

    @SuppressLint("ClickableViewAccessibility")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_ar_floor_chess);

        launchedFromNormalMode = getIntent().getBooleanExtra(EXTRA_LAUNCHED_FROM_NORMAL, false);

        glSurfaceView = findViewById(R.id.arGlSurfaceView);
        virtualCursorOverlay = findViewById(R.id.arVirtualCursorOverlay);
        tvTurnStatus = findViewById(R.id.tvArTurnStatus);
        tvTrackingBadge = findViewById(R.id.tvArTrackingBadge);
        tvInteractionStatus = findViewById(R.id.tvArInteractionStatus);
        tvLastMove = findViewById(R.id.tvArLastMove);
        tvInstructionBanner = findViewById(R.id.tvArInstructionBanner);
        btnArSize = findViewById(R.id.btnArSize);
        btnArInputMode = findViewById(R.id.btnArInputMode);
        btnArDepth = findViewById(R.id.btnArDepth);

        glRenderer = new ArChessGlRenderer(this, this);
        handFeeder = new ArCoreHandFrameFeeder(this, this);

        glSurfaceView.setPreserveEGLContextOnPause(true);
        glSurfaceView.setEGLContextClientVersion(2);
        glSurfaceView.setEGLConfigChooser(8, 8, 8, 8, 16, 0);
        glSurfaceView.setRenderer(glRenderer);
        glSurfaceView.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);

        glSurfaceView.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                if (!glRenderer.isBoardPlaced() || !fingerMouseActive) {
                    glRenderer.queueTap(event.getX(), event.getY());
                } else {
                    // Touchscreen always stays usable as instant fallback even in Finger Mouse mode
                    glRenderer.queueTap(event.getX(), event.getY());
                }
            }
            return true;
        });

        cameraPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> {
                    if (granted) {
                        ensureArSessionAndResume();
                    } else {
                        showUnavailableAndReturn("Camera Permission Required",
                                "Camera permission is required for AR Floor Chess. Normal 3D Chess remains available.");
                    }
                }
        );

        btnArSize.setOnClickListener(v -> {
            BoardSize next = glRenderer.getBoardSize().next();
            glRenderer.queueBoardSize(next);
            btnArSize.setText(switch (next) {
                case SMALL -> "Size: Small";
                case MEDIUM -> "Size: Med";
                case LARGE -> "Size: Large";
            });
            showTemporaryPrompt("Board size set to " + next.getLabel() + ".");
        });

        findViewById(R.id.btnArRotate).setOnClickListener(v -> {
            glRenderer.queueRotateBoard(45.0f);
            showTemporaryPrompt("Rotated board +45°.");
        });

        findViewById(R.id.btnArReposition).setOnClickListener(v -> {
            glRenderer.queueReposition();
            tvInstructionBanner.setText(getString(R.string.ar_prompt_scan));
        });

        btnArInputMode.setOnClickListener(v -> toggleFingerMouseInput());

        btnArDepth.setOnClickListener(v -> {
            boolean next = !glRenderer.isDepthOcclusionEnabled();
            glRenderer.setDepthOcclusionEnabled(next);
            btnArDepth.setText(next ? "Depth: ON" : "Depth: OFF");
            btnArDepth.setTextColor(ContextCompat.getColor(this,
                    next ? R.color.accent_emerald : R.color.text_secondary));
        });

        findViewById(R.id.btnArUndo).setOnClickListener(v -> {
            ChessGame game = SharedChessSession.getGame();
            if (game.undo()) {
                refreshChessHud();
                showTemporaryPrompt("Undid last move.");
            } else {
                showTemporaryPrompt("Nothing to undo.");
            }
        });

        findViewById(R.id.btnArRestart).setOnClickListener(v -> {
            SharedChessSession.getGame().restart();
            refreshChessHud();
            showTemporaryPrompt("Match restarted.");
        });

        findViewById(R.id.btnArMoves).setOnClickListener(v -> showMoveHistoryDialog());

        findViewById(R.id.btnBackToNormal).setOnClickListener(v -> returnToNormalChess());

        refreshChessHud();
        updateInputModeUi();
    }

    private void toggleFingerMouseInput() {
        fingerMouseActive = !fingerMouseActive;
        virtualButtonDown = false;
        if (fingerMouseActive) {
            handFeeder.start();
            glRenderer.setHandFeeder(handFeeder);
        } else {
            handFeeder.stop();
            glRenderer.setHandFeeder(null);
            glRenderer.queueCancelDrag();
            virtualCursorOverlay.updateCursor(false, 0.5f, 0.5f, false, false);
        }
        updateInputModeUi();
    }

    private void updateInputModeUi() {
        if (fingerMouseActive) {
            btnArInputMode.setText("Finger AR");
            tvInteractionStatus.setText("Finger Mouse Active • Touch also works");
        } else {
            btnArInputMode.setText("Touch AR");
            tvInteractionStatus.setText("Touch AR Ready • Tap piece & square");
        }
    }

    private void returnToNormalChess() {
        if (!launchedFromNormalMode) {
            startActivity(new Intent(this, GameActivity.class));
        }
        finish();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshChessHud();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
            return;
        }
        ensureArSessionAndResume();
    }

    private void ensureArSessionAndResume() {
        try {
            if (arSession == null) {
                ArCoreApk.InstallStatus installStatus =
                        ArCoreApk.getInstance().requestInstall(this, !arInstallRequested);
                if (installStatus == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                    arInstallRequested = true;
                    return;
                }
                arSession = new Session(this);
                Config config = new Config(arSession);
                config.setPlaneFindingMode(Config.PlaneFindingMode.HORIZONTAL);
                config.setUpdateMode(Config.UpdateMode.LATEST_CAMERA_IMAGE);
                config.setFocusMode(Config.FocusMode.AUTO);
                config.setLightEstimationMode(Config.LightEstimationMode.ENVIRONMENTAL_HDR);

                boolean depthSupported = arSession.isDepthModeSupported(Config.DepthMode.AUTOMATIC);
                if (depthSupported) {
                    config.setDepthMode(Config.DepthMode.AUTOMATIC);
                    btnArDepth.setVisibility(View.VISIBLE);
                } else {
                    config.setDepthMode(Config.DepthMode.DISABLED);
                    btnArDepth.setVisibility(View.GONE);
                }
                arSession.configure(config);
                glRenderer.setSession(arSession, depthSupported);
            }

            arSession.resume();
            glSurfaceView.onResume();
            if (fingerMouseActive) {
                handFeeder.start();
                glRenderer.setHandFeeder(handFeeder);
            }
        } catch (UnavailableArcoreNotInstalledException | UnavailableUserDeclinedInstallationException ex) {
            showUnavailableAndReturn("Google Play Services for AR Required",
                    "Please install or enable Google Play Services for AR to use AR Floor Chess.");
        } catch (UnavailableApkTooOldException ex) {
            showUnavailableAndReturn("ARCore Update Required",
                    "Please update Google Play Services for AR from the Play Store to use AR Floor Chess.");
        } catch (UnavailableSdkTooOldException | UnavailableDeviceNotCompatibleException ex) {
            showUnavailableAndReturn("Device Not ARCore Supported",
                    "This device or OS version does not support Google ARCore. Returning to Normal 3D Chess.");
        } catch (CameraNotAvailableException ex) {
            showUnavailableAndReturn("Rear Camera Unavailable",
                    "Another app is using the rear camera. Please close it or switch to Normal 3D Chess.");
        } catch (Throwable ex) {
            showUnavailableAndReturn("AR Session Error",
                    "Unable to start ARCore session (" + ex.getMessage() + ").");
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (handFeeder != null) {
            handFeeder.stop();
        }
        if (glRenderer != null) {
            glRenderer.setHandFeeder(null);
        }
        glSurfaceView.onPause();
        if (arSession != null) {
            arSession.pause();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (handFeeder != null) {
            handFeeder.release();
        }
        if (glRenderer != null) {
            glSurfaceView.queueEvent(glRenderer::releaseGlResources);
        }
        if (arSession != null) {
            arSession.close();
            arSession = null;
        }
    }

    @Override
    public void onPlacementStateChanged(BoardPlacementState state) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            switch (state) {
                case SCANNING_FLOOR -> {
                    tvTrackingBadge.setText("SCANNING FLOOR");
                    tvTrackingBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_cyan));
                    tvInstructionBanner.setText(getString(R.string.ar_prompt_scan));
                }
                case FLOOR_READY -> {
                    tvTrackingBadge.setText("FLOOR DETECTED");
                    tvTrackingBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald));
                    tvInstructionBanner.setText(getString(R.string.ar_prompt_detected));
                }
                case PLACED -> {
                    tvTrackingBadge.setText("BOARD LOCKED");
                    tvTrackingBadge.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald));
                    tvInstructionBanner.setText(getString(R.string.ar_prompt_placed));
                }
                case TRACKING_LOST -> {
                    tvTrackingBadge.setText("TRACKING PAUSED");
                    tvTrackingBadge.setTextColor(ContextCompat.getColor(this, R.color.danger_red));
                    tvInstructionBanner.setText("Tracking temporarily lost — pan slowly over a lit area to recover.");
                }
            }
        });
    }

    @Override
    public void onMoveCommitted(String algebraic, ChessGame game) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            refreshChessHud();
            tvInstructionBanner.setText("Played " + algebraic);
        });
    }

    @Override
    public void onSelectionChanged(ChessPiece piece, String actionText) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            tvInteractionStatus.setText(actionText);
        });
    }

    @Override
    public void onFeedbackMessage(String message) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            showTemporaryPrompt(message);
        });
    }

    @Override
    public void onPromotionRequired(int fromFile, int fromRank, int toFile, int toRank) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            String[] labels = {"Queen", "Rook", "Bishop", "Knight"};
            Type[] choices = {Type.QUEEN, Type.ROOK, Type.BISHOP, Type.KNIGHT};
            new AlertDialog.Builder(this)
                    .setTitle("Promote Pawn")
                    .setCancelable(false)
                    .setItems(labels, (d, which) -> {
                        SharedChessSession.getGame().tryMoveWithResult(
                                fromFile, fromRank, toFile, toRank, choices[which]);
                        refreshChessHud();
                        tvInstructionBanner.setText("Promoted pawn to " + labels[which] + "!");
                    })
                    .show();
        });
    }

    @Override
    public void onDepthStateUpdated(boolean depthReceiving) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (btnArDepth.getVisibility() == View.VISIBLE && glRenderer.isDepthOcclusionEnabled()) {
                btnArDepth.setText(depthReceiving ? "Depth: ON" : "Depth: Init");
            }
        });
    }

    @Override
    public void onArHandTracking(HandTrackingResult result, TrackingStatus status, double fps) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || !fingerMouseActive || result == null) {
                return;
            }
            if (result.getHandStatus() == HandStatus.HAND_LOST
                    || result.getHandStatus() == HandStatus.HAND_NOT_DETECTED
                    || !result.hasCursor()) {
                virtualButtonDown = false;
                virtualCursorOverlay.updateCursor(false, 0.5f, 0.5f, false, false);
                glRenderer.queueCancelDrag();
                tvInteractionStatus.setText(String.format(Locale.US, "%s • %.1f FPS",
                        status.getLabel(), fps));
                return;
            }

            boolean portrait = glSurfaceView.getHeight() > glSurfaceView.getWidth();
            float[] mapped = CursorStateTracker.mapCameraToBoard(
                    result.getSmoothedIndexX(), result.getSmoothedIndexY(), portrait);
            float sx = mapped[0] * glSurfaceView.getWidth();
            float sy = mapped[1] * glSurfaceView.getHeight();

            GestureState gesture = result.getGestureState();
            switch (gesture) {
                case PINCH_DETECTED -> {
                    if (!virtualButtonDown) {
                        virtualButtonDown = true;
                        if (!glRenderer.isBoardPlaced()) {
                            glRenderer.queueTap(sx, sy);
                        } else {
                            glRenderer.queuePointerDown(sx, sy);
                        }
                    } else if (glRenderer.isBoardPlaced()) {
                        glRenderer.queuePointerDrag(sx, sy);
                    }
                }
                case PINCH_HOLDING, RELEASE_CONFIRMING -> {
                    if (glRenderer.isBoardPlaced()) {
                        if (virtualButtonDown) {
                            glRenderer.queuePointerDrag(sx, sy);
                        } else {
                            glRenderer.queuePointerMove(sx, sy);
                        }
                    }
                }
                case PINCH_RELEASED -> {
                    boolean wasDown = virtualButtonDown;
                    virtualButtonDown = false;
                    if (wasDown && glRenderer.isBoardPlaced()) {
                        glRenderer.queuePointerUp(sx, sy);
                    }
                }
                case NO_PINCH, PINCH_CONFIRMING -> {
                    virtualButtonDown = false;
                    if (glRenderer.isBoardPlaced()) {
                        glRenderer.queuePointerMove(sx, sy);
                    }
                }
            }

            virtualCursorOverlay.updateCursor(true, mapped[0], mapped[1], virtualButtonDown, virtualButtonDown);
            tvInteractionStatus.setText(String.format(Locale.US, "%s • %.1f FPS",
                    status.getLabel(), fps));
        });
    }

    private void refreshChessHud() {
        ChessGame g = SharedChessSession.getGame();
        String turn = g.getCurrentTurn().name();
        GameState state = g.getGameState();
        String stateText = switch (state) {
            case CHECK -> turn + "'S TURN — CHECK!";
            case CHECKMATE -> "CHECKMATE! " + g.getCurrentTurn().opposite().name() + " WINS";
            case STALEMATE -> "STALEMATE — DRAW";
            default -> turn + "'S TURN";
        };
        tvTurnStatus.setText(stateText);
        tvLastMove.setText("Move: " + g.getLastMoveText());
    }

    private void showTemporaryPrompt(String text) {
        tvInstructionBanner.setText(text);
    }

    private void showMoveHistoryDialog() {
        List<String> moves = SharedChessSession.getGame().getMoveHistory();
        StringBuilder sb = new StringBuilder();
        if (moves.isEmpty()) {
            sb.append("No moves played yet.");
        } else {
            for (int i = 0; i < moves.size(); i += 2) {
                int num = (i / 2) + 1;
                sb.append(num).append(". ").append(moves.get(i));
                if (i + 1 < moves.size()) {
                    sb.append("   ").append(moves.get(i + 1));
                }
                sb.append('\n');
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("Move History (" + moves.size() + " plies)")
                .setMessage(sb.toString())
                .setPositiveButton("Close", null)
                .show();
    }

    private void showUnavailableAndReturn(String title, String message) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setCancelable(false)
                .setPositiveButton("Normal 3D Chess", (d, w) -> returnToNormalChess())
                .setNegativeButton("Close", (d, w) -> finish())
                .show();
    }
}
