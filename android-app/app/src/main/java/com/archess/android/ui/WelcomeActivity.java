package com.archess.android.ui;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.archess.android.R;
import com.archess.android.arcore.ArCoreAvailabilityHelper;
import com.archess.android.arcore.ArCoreAvailabilityHelper.Status;

/**
 * Entry Activity for the native offline Android AR Chess application, offering:
 * <ul>
 *   <li>NORMAL 3D CHESS ({@link GameActivity})</li>
 *   <li>AR FLOOR CHESS ({@link ArFloorChessActivity}, backed by Google ARCore)</li>
 * </ul>
 */
public class WelcomeActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_welcome);

        Button btnNormalChess = findViewById(R.id.btnNormalChess);
        Button btnArFloorChess = findViewById(R.id.btnArFloorChess);
        Button btnHowTo = findViewById(R.id.btnHowToPlay);
        Button btnExit = findViewById(R.id.btnExitApp);

        btnNormalChess.setOnClickListener(v -> startActivity(new Intent(this, GameActivity.class)));

        btnArFloorChess.setOnClickListener(v -> launchArFloorChessSafely(btnArFloorChess));

        btnHowTo.setOnClickListener(v -> showHowToDialog());
        btnExit.setOnClickListener(v -> finishAffinity());
    }

    private void launchArFloorChessSafely(Button triggerButton) {
        triggerButton.setEnabled(false);
        ArCoreAvailabilityHelper.checkSupport(this, (status, detail) -> {
            triggerButton.setEnabled(true);
            if (isFinishing() || isDestroyed()) {
                return;
            }
            if (status == Status.UNSUPPORTED) {
                new AlertDialog.Builder(this)
                        .setTitle("ARCore Unavailable")
                        .setMessage(detail)
                        .setPositiveButton("Use Normal 3D Chess", (d, w) ->
                                startActivity(new Intent(this, GameActivity.class)))
                        .setNegativeButton("Close", null)
                        .show();
                return;
            }
            startActivity(new Intent(this, ArFloorChessActivity.class));
        });
    }

    private void showHowToDialog() {
        new AlertDialog.Builder(this)
                .setTitle("AR Chess — Normal 3D & ARCore Guide")
                .setMessage(
                        "NORMAL 3D CHESS:\n"
                                + "• Finger Virtual Mouse: Rear camera runs silently in the background (or toggle CAMERA VIEW ON). Move your index finger to glide the cyan pointer and pinch thumb + index to pick up, drag, and release pieces.\n"
                                + "• Touchscreen Mode: Tap or drag pieces directly, orbit with 1-finger drag, and pinch with 2 fingers to zoom.\n\n"
                                + "AR FLOOR CHESS (Google ARCore):\n"
                                + "1. Slowly pan your phone over the room floor until subtle cyan floor grid tiles appear.\n"
                                + "2. Tap on the detected floor to anchor the 3D miniature chessboard in real space.\n"
                                + "3. Tap any friendly piece and tap its destination square (or switch to Finger Mouse).\n"
                                + "4. Adjust Size (Small/Med/Large), Rotate, Reposition, or return to Normal 3D anytime without losing your game!"
                )
                .setPositiveButton("Got It", null)
                .show();
    }
}
