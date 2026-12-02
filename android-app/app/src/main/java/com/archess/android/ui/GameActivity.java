package com.archess.android.ui;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import com.archess.android.R;
import com.archess.android.ar.ArChessOverlayView;
import com.archess.android.arcore.ArCoreAvailabilityHelper;
import com.archess.android.arcore.ArCoreAvailabilityHelper.Status;
import com.archess.android.camera.RearCameraController;
import com.archess.android.hand.AndroidHandTracker;
import com.archess.android.hand.CursorStateTracker.TrackingStatus;
import com.archess.engine.ChessGame;
import com.archess.engine.ChessPiece;
import com.archess.engine.ChessPiece.Type;
import com.archess.engine.GameState;
import com.archess.handtracking.HandTrackingResult;
import com.archess.handtracking.PinchDetector;
import java.util.List;
import java.util.Locale;

/**
 * Full-screen offline Android AR Chess gameplay Activity managing:
 * <ul>
 *   <li>Single CameraX rear-camera lifecycle binding Preview + ImageAnalysis together</li>
 *   <li>CAMERA VIEW [ON / OFF] visibility toggle without stopping background tracking</li>
 *   <li>High-contrast virtual mouse arrow cursor with pinch drag-and-drop &amp; full touchscreen controls</li>
 * </ul>
 */
public class GameActivity extends AppCompatActivity
        implements RearCameraController.Callback, ArChessOverlayView.GameListener {

    private View gameRootContainer;
    private ArChessOverlayView arOverlayView;
    private View pipCameraContainer;
    private PreviewView pipPreviewView;
    private View topHudBar;
    private View bottomControlBar;

    private TextView tvTurnStatus;
    private TextView tvCameraStatus;
    private TextView tvCursorStatus;
    private TextView tvLastMove;
    private TextView tvBannerMessage;
    private Button btnCameraViewToggle;
    private Button btnModeToggle;

    private AndroidHandTracker handTracker;
    private RearCameraController cameraController;
    private Button btnSwitchToArFloor;

    private boolean fingerModeRequested = true;
    private boolean cameraViewVisible = false;
    private boolean cameraPermissionMissing = false;
    private boolean cameraErrorActive = false;

    private ActivityResultLauncher<String> cameraPermissionLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_game);

        gameRootContainer = findViewById(R.id.gameRootContainer);
        arOverlayView = findViewById(R.id.arOverlayView);
        pipCameraContainer = findViewById(R.id.pipCameraContainer);
        pipPreviewView = findViewById(R.id.pipPreviewView);
        topHudBar = findViewById(R.id.topHudBar);
        bottomControlBar = findViewById(R.id.bottomControlBar);

        tvTurnStatus = findViewById(R.id.tvTurnStatus);
        tvCameraStatus = findViewById(R.id.tvCameraStatus);
        tvCursorStatus = findViewById(R.id.tvCursorStatus);
        tvLastMove = findViewById(R.id.tvLastMove);
        tvBannerMessage = findViewById(R.id.tvBannerMessage);
        btnCameraViewToggle = findViewById(R.id.btnCameraViewToggle);
        btnModeToggle = findViewById(R.id.btnModeToggle);

        handTracker = new AndroidHandTracker(this);
        cameraController = new RearCameraController(this, handTracker, this);
        arOverlayView.setGameListener(this);

        installMovablePipTouchHandler();
        updateBoardSafeInsets();

        cameraPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> {
                    if (granted) {
                        cameraPermissionMissing = false;
                        clearBanner();
                        enableFingerMouseMode();
                    } else {
                        cameraPermissionMissing = true;
                        cameraViewVisible = false;
                        updateCameraViewUi();
                        switchToTouchOnlyMode(getString(R.string.permission_denied_msg));
                    }
                }
        );

        btnCameraViewToggle.setOnClickListener(v -> toggleCameraView());
        btnModeToggle.setOnClickListener(v -> toggleInteractionMode());
        btnSwitchToArFloor = findViewById(R.id.btnSwitchToArFloor);
        btnSwitchToArFloor.setOnClickListener(v -> switchToArFloorMode());
        findViewById(R.id.btnUndo).setOnClickListener(v -> {
            if (arOverlayView.undoMove()) {
                refreshChessHud();
                clearBanner();
            } else {
                showBanner("Nothing to undo.");
            }
        });
        findViewById(R.id.btnRestart).setOnClickListener(v -> {
            arOverlayView.restartGame();
            refreshChessHud();
            showBanner("Board reset to starting position.");
        });
        findViewById(R.id.btnMoves).setOnClickListener(v -> showMoveHistoryDialog());
        findViewById(R.id.btnSettings).setOnClickListener(v -> showSettingsDialog());
        findViewById(R.id.btnExitGame).setOnClickListener(v -> {
            cameraController.stopCamera();
            finish();
        });

        refreshChessHud();
        updateCameraViewUi();
        arOverlayView.post(this::requestAndStartCameraIfWanted);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void installMovablePipTouchHandler() {
        pipCameraContainer.setOnTouchListener(new View.OnTouchListener() {
            private float dX;
            private float dY;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN -> {
                        dX = v.getX() - event.getRawX();
                        dY = v.getY() - event.getRawY();
                        return true;
                    }
                    case MotionEvent.ACTION_MOVE -> {
                        float maxX = Math.max(0f, gameRootContainer.getWidth() - v.getWidth());
                        float maxY = Math.max(0f, gameRootContainer.getHeight() - v.getHeight());
                        float nextX = Math.max(0f, Math.min(maxX, event.getRawX() + dX));
                        float nextY = Math.max(0f, Math.min(maxY, event.getRawY() + dY));
                        v.setX(nextX);
                        v.setY(nextY);
                        return true;
                    }
                }
                return false;
            }
        });
    }

    private void updateBoardSafeInsets() {
        arOverlayView.post(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            int top = topHudBar.getBottom() + 10;
            int bottom = (arOverlayView.getHeight() - bottomControlBar.getTop()) + 10;
            arOverlayView.setSafeInsets(top, bottom);
        });
    }

    /**
     * Toggles CAMERA VIEW [ON / OFF] visibility ONLY.
     * Does NOT stop/unbind the camera, inference thread, or Finger Mouse tracking.
     */
    private void toggleCameraView() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            cameraPermissionMissing = true;
            cameraViewVisible = true;
            fingerModeRequested = true;
            updateCameraViewUi();
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
            return;
        }

        cameraPermissionMissing = false;
        cameraViewVisible = !cameraViewVisible;

        if (!fingerModeRequested) {
            fingerModeRequested = true;
        }
        if (!cameraController.isActive()) {
            enableFingerMouseMode();
        } else {
            updateCameraViewUi();
        }
    }

    private void updateCameraViewUi() {
        if (cameraViewVisible && fingerModeRequested && !cameraPermissionMissing && !cameraErrorActive) {
            pipCameraContainer.setVisibility(View.VISIBLE);
            cameraController.setPreviewSurfaceProvider(pipPreviewView.getSurfaceProvider());
            btnCameraViewToggle.setText(R.string.btn_camera_view_on);
            btnCameraViewToggle.setBackgroundResource(R.drawable.bg_btn_primary);
            btnCameraViewToggle.setTextColor(ContextCompat.getColor(this, R.color.bg_deep_slate));
        } else {
            pipCameraContainer.setVisibility(View.GONE);
            cameraController.setPreviewSurfaceProvider(null);
            btnCameraViewToggle.setText(R.string.btn_camera_view_off);
            btnCameraViewToggle.setBackgroundResource(R.drawable.bg_btn_secondary);
            btnCameraViewToggle.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
        }

        if (cameraErrorActive) {
            tvCameraStatus.setText(R.string.camera_status_error);
            tvCameraStatus.setTextColor(ContextCompat.getColor(this, R.color.danger_red));
        } else if (cameraPermissionMissing) {
            tvCameraStatus.setText(R.string.camera_status_perm);
            tvCameraStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_gold));
        } else if (!fingerModeRequested) {
            tvCameraStatus.setText(R.string.camera_status_touch);
            tvCameraStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
        } else if (cameraViewVisible) {
            tvCameraStatus.setText(R.string.camera_status_visible);
            tvCameraStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_cyan));
        } else {
            tvCameraStatus.setText(R.string.camera_status_bg);
            tvCameraStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald));
        }
    }

    private void toggleInteractionMode() {
        if (fingerModeRequested) {
            fingerModeRequested = false;
            cameraViewVisible = false;
            switchToTouchOnlyMode("Switched to Touch Mode.");
        } else {
            fingerModeRequested = true;
            requestAndStartCameraIfWanted();
        }
    }

    private void requestAndStartCameraIfWanted() {
        if (!fingerModeRequested || isFinishing() || isDestroyed()) {
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            cameraPermissionMissing = false;
            enableFingerMouseMode();
        } else if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            cameraPermissionMissing = true;
            updateCameraViewUi();
            new AlertDialog.Builder(this)
                    .setTitle("Camera Permission Required")
                    .setMessage("AR Chess tracks your index finger via the rear camera (preview hidden by default, toggleable with CAMERA VIEW ON/OFF).")
                    .setPositiveButton("Allow", (d, w) ->
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA))
                    .setNegativeButton("Use Touch Mode", (d, w) ->
                            switchToTouchOnlyMode(getString(R.string.permission_denied_msg)))
                    .show();
        } else {
            cameraPermissionMissing = true;
            updateCameraViewUi();
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
        }
    }

    private void enableFingerMouseMode() {
        clearBanner();
        cameraErrorActive = false;
        arOverlayView.setFingerMouseMode(true);
        btnModeToggle.setText(R.string.btn_mode_touch);
        updateCameraViewUi();
        tvCursorStatus.setText("CAMERA ACTIVE • Point index finger & pinch");
        cameraController.startRearCamera(this);
    }

    private void switchToTouchOnlyMode(String notice) {
        fingerModeRequested = false;
        cameraViewVisible = false;
        arOverlayView.setFingerMouseMode(false);
        cameraController.stopCamera();
        btnModeToggle.setText(R.string.btn_mode_finger);
        updateCameraViewUi();
        tvCursorStatus.setText("Touch Mode Active • Tap or drag pieces");
        if (notice != null && !notice.isEmpty()) {
            showBanner(notice);
        }
    }

    @Override
    public void onCameraStarted() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            cameraErrorActive = false;
            cameraPermissionMissing = false;
            arOverlayView.setFingerMouseMode(true);
            btnModeToggle.setText(R.string.btn_mode_touch);
            updateCameraViewUi();
            tvCursorStatus.setText("CAMERA ACTIVE • Point index finger & pinch");
        });
    }

    @Override
    public void onCameraStopped() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            arOverlayView.hideVirtualCursorAndCancelDrag();
            if (!fingerModeRequested) {
                btnModeToggle.setText(R.string.btn_mode_finger);
                tvCursorStatus.setText("Touch Mode Active • Tap or drag pieces");
            }
            updateCameraViewUi();
        });
    }

    @Override
    public void onCameraError(String message) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            cameraErrorActive = true;
            cameraViewVisible = false;
            fingerModeRequested = false;
            arOverlayView.setFingerMouseMode(false);
            btnModeToggle.setText(R.string.btn_mode_finger);
            updateCameraViewUi();
            tvCursorStatus.setText("Touch Mode Active");
            showBanner(message);
        });
    }

    @Override
    public void onTrackingFrame(HandTrackingResult result, TrackingStatus status, double trackingFps) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        arOverlayView.onTrackingUpdate(result, status, trackingFps);
    }

    @Override
    public void onTrackingHudUpdate(TrackingStatus status, boolean cursorVisible, double trackingFps) {
        if (!arOverlayView.isFingerMouseMode()) {
            return;
        }
        String label = (status != null) ? status.getLabel() : TrackingStatus.SEARCHING_FOR_HAND.getLabel();
        if (trackingFps > 0.0) {
            tvCursorStatus.setText(String.format(Locale.US, "%s • %.1f FPS", label, trackingFps));
        } else {
            tvCursorStatus.setText(label);
        }
    }

    @Override
    public void onMoveCommitted(String algebraic, ChessGame game) {
        clearBanner();
        refreshChessHud();
    }

    @Override
    public void onPromotionRequired(int fromFile, int fromRank, int toFile, int toRank) {
        String[] labels = {"Queen", "Rook", "Bishop", "Knight"};
        Type[] choices = {Type.QUEEN, Type.ROOK, Type.BISHOP, Type.KNIGHT};
        new AlertDialog.Builder(this)
                .setTitle("Promote Pawn")
                .setCancelable(false)
                .setItems(labels, (dialog, which) ->
                        arOverlayView.commitMoveWithPromotion(fromFile, fromRank, toFile, toRank, choices[which]))
                .show();
    }

    private void switchToArFloorMode() {
        btnSwitchToArFloor.setEnabled(false);
        ArCoreAvailabilityHelper.checkSupport(this, (status, detail) -> {
            btnSwitchToArFloor.setEnabled(true);
            if (isFinishing() || isDestroyed()) {
                return;
            }
            if (status == Status.UNSUPPORTED) {
                new AlertDialog.Builder(this)
                        .setTitle("ARCore Unavailable")
                        .setMessage(detail)
                        .setPositiveButton("Stay in Normal 3D", null)
                        .show();
                return;
            }
            // ARCore must exclusively own the rear camera while AR Floor Chess is active
            cameraController.stopCamera();
            Intent intent = new Intent(this, ArFloorChessActivity.class);
            intent.putExtra(ArFloorChessActivity.EXTRA_LAUNCHED_FROM_NORMAL, true);
            startActivity(intent);
        });
    }

    @Override
    public void onSelectionChanged(ChessPiece piece, String actionText) {
        if (!arOverlayView.isFingerMouseMode()) {
            tvCursorStatus.setText("Touch: " + actionText);
        }
    }

    @Override
    public void onFeedbackMessage(String message) {
        showBanner(message);
    }

    private void refreshChessHud() {
        ChessGame g = arOverlayView.getChessGame();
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

    private void showBanner(String msg) {
        tvBannerMessage.setText(msg);
        tvBannerMessage.setVisibility(View.VISIBLE);
        updateBoardSafeInsets();
    }

    private void clearBanner() {
        if (tvBannerMessage.getVisibility() != View.GONE) {
            tvBannerMessage.setVisibility(View.GONE);
            updateBoardSafeInsets();
        }
    }

    private void showMoveHistoryDialog() {
        List<String> moveHistoryLog = arOverlayView.getChessGame().getMoveHistory();
        StringBuilder sb = new StringBuilder();
        if (moveHistoryLog.isEmpty()) {
            sb.append("No moves played yet.");
        } else {
            for (int i = 0; i < moveHistoryLog.size(); i += 2) {
                int moveNum = (i / 2) + 1;
                sb.append(moveNum).append(". ").append(moveHistoryLog.get(i));
                if (i + 1 < moveHistoryLog.size()) {
                    sb.append("   ").append(moveHistoryLog.get(i + 1));
                }
                sb.append('\n');
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("Move History (" + moveHistoryLog.size() + " plies)")
                .setMessage(sb.toString())
                .setPositiveButton("Close", null)
                .show();
    }

    private void showSettingsDialog() {
        float density = getResources().getDisplayMetrics().density;
        int pad = Math.round(18 * density);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(pad, pad / 2, pad, pad / 2);

        PinchDetector pd = handTracker.getPinchDetector();
        TextView tvSens = new TextView(this);
        tvSens.setText(String.format(Locale.US, "Pinch Click Threshold: %.2f (Release: %.2f)",
                pd.getPinchStartThreshold(), pd.getPinchReleaseThreshold()));
        container.addView(tvSens);

        SeekBar sbSens = new SeekBar(this);
        sbSens.setMax(34);
        sbSens.setProgress(Math.round((pd.getPinchStartThreshold() - PinchDetector.MIN_START_THRESHOLD) * 100.0f));
        sbSens.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                float start = PinchDetector.MIN_START_THRESHOLD + (progress / 100.0f);
                pd.setThresholds(start, start + 0.16f);
                tvSens.setText(String.format(Locale.US, "Pinch Click Threshold: %.2f (Release: %.2f)",
                        pd.getPinchStartThreshold(), pd.getPinchReleaseThreshold()));
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        container.addView(sbSens);

        new AlertDialog.Builder(this)
                .setTitle("AR Chess Settings")
                .setView(container)
                .setNeutralButton("Calibrate Pinch", (d, w) -> {
                    if (pd.calibrateFromCurrentHand()) {
                        showBanner(String.format(Locale.US, "Calibrated pinch threshold: %.2f", pd.getPinchStartThreshold()));
                    } else {
                        showBanner("Hold a pinch in front of the rear camera to calibrate.");
                    }
                })
                .setNegativeButton("Reset 3D View", (d, w) -> arOverlayView.resetCameraView())
                .setPositiveButton("Done", null)
                .show();
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        updateBoardSafeInsets();
    }

    @Override
    protected void onResume() {
        super.onResume();
        arOverlayView.clearSelection();
        arOverlayView.invalidate();
        refreshChessHud();
        if (fingerModeRequested
                && !cameraController.isActive()
                && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            cameraController.startRearCamera(this);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (cameraController != null && cameraController.isActive()) {
            cameraController.stopCamera();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (cameraController != null) {
            cameraController.release();
        }
        if (handTracker != null) {
            handTracker.close();
        }
    }
}
