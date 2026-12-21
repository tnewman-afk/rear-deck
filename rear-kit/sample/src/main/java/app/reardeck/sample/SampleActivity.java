package app.reardeck.sample;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A stock screen: gradient background, a title and buttons starting at the very left edge. */
public class SampleActivity extends Activity {
    private int taps;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(255, 122, 89), Color.rgb(196, 58, 140), Color.rgb(74, 40, 140)}));
        TextView title = new TextView(this);
        title.setText("Behind the cameras");
        title.setTextSize(26);
        title.setTextColor(Color.WHITE);
        root.addView(title);
        LinearLayout row = new LinearLayout(this);
        for (String name : new String[]{"Left", "Middle", "Right"}) {
            Button b = new Button(this);
            b.setText(name);
            b.setOnClickListener(v -> title.setText(name + " tapped " + ++taps));
            row.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        }
        root.addView(row);
        setContentView(root);
    }
}
