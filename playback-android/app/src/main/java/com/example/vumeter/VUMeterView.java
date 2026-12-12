package com.example.vumeter;

import android.opengl.GLSurfaceView;

import android.content.Context;
import android.util.AttributeSet;


public class VUMeterView extends GLSurfaceView {

    private final VUMeterRenderer renderer;


    public VUMeterView(Context context)
    {
        this(context, null);
    }

    public VUMeterView(Context context, AttributeSet attrs)
    {
        this(context, attrs, 0);
    }

    public VUMeterView(Context context, AttributeSet attrs, int defStyle)
    {
        super(context, attrs);

        setEGLContextClientVersion(2);

        renderer = new VUMeterRenderer(context);
        setRenderer(renderer);
    }

    void setLevels(int rms, int peak) {
        renderer.setLevels(rms, peak);
    }
}
