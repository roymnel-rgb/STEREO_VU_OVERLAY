package com.example.vumeter;

interface AudioReceiverListener {
    void onUpdateRMS(int leftRms, int leftPeak, int rightRms, int rightPeak);
    void onCaptureUnavailable();
}
