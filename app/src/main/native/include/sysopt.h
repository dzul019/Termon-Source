#ifndef SYSOPT_H
#define SYSOPT_H

namespace sysopt {

void applyAll();
void applyThermal();
void applyPerformance();
void applyBattery();
void applyNetwork();
void applyMemory();
void applyIO();
void applyEntropy();
void applyGPU();
void applyDisplay();
void applyAudio();
void applyTouch();
void applySched();
void applyProcess();
void applyFS();
void applyWatchdog();
void applyVM();

int getCPUTemp();
int getGPUTemp();
int getBatteryTemp();

}

#endif
