package com.melvin.galeria;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.FrameLayout;

public class SquareFrame extends FrameLayout {
    public SquareFrame(Context c) { super(c); }
    public SquareFrame(Context c, AttributeSet a) { super(c, a); }
    @Override protected void onMeasure(int w, int h) { super.onMeasure(w, w); }
}
