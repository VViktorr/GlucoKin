# The compact phone debug APK can fail ART verification in InteractiveGlucoseChart.
# Retain R8 shrinking while disabling bytecode optimizations for compact mobile debug.
-dontoptimize
