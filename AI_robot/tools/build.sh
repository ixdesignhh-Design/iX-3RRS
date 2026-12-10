#!/bin/bash
# build.sh <sketch_dir> <out_dir> [extra cflags]  – kompilacja szkicu Arduino dla ATmega2560
set -e
SK=$1; OUT=$2; EXTRA=$3
CORE=/home/claude/tools/ArduinoCore-avr/cores/arduino
VAR=/home/claude/tools/ArduinoCore-avr/variants/mega
EEP=/home/claude/tools/ArduinoCore-avr/libraries/EEPROM/src
NEO=/home/claude/tools/Adafruit_NeoPixel
mkdir -p $OUT/obj; rm -f $OUT/obj/*.o
FL="-mmcu=atmega2560 -DF_CPU=16000000L -DARDUINO=10819 -DARDUINO_AVR_MEGA2560 -DARDUINO_ARCH_AVR -Os -ffunction-sections -fdata-sections -flto -I$CORE -I$VAR -I$EEP -I$NEO -I$SK $EXTRA"
for f in $CORE/*.c; do avr-gcc $FL -c $f -o $OUT/obj/core_$(basename $f).o; done
for f in $CORE/*.cpp; do avr-g++ $FL -std=gnu++11 -fno-exceptions -fno-threadsafe-statics -c $f -o $OUT/obj/core_$(basename $f).o; done
for f in $CORE/*.S; do avr-gcc $FL -x assembler-with-cpp -c $f -o $OUT/obj/core_$(basename $f).o; done
avr-g++ $FL -std=gnu++11 -fno-exceptions -c $NEO/Adafruit_NeoPixel.cpp -o $OUT/obj/neo.o
avr-gcc $FL -c $NEO/esp.c -o $OUT/obj/neoesp.o 2>/dev/null || true
cp $SK/*.ino $OUT/main.cpp
sed -i '1i #include <Arduino.h>' $OUT/main.cpp
avr-g++ $FL -std=gnu++11 -fno-exceptions -fno-threadsafe-statics -Wall -c $OUT/main.cpp -o $OUT/obj/main.o
for f in $SK/*.cpp; do avr-g++ $FL -std=gnu++11 -fno-exceptions -fno-threadsafe-statics -Wall -Wno-misleading-indentation -c $f -o $OUT/obj/sk_$(basename $f).o; done
avr-gcc -mmcu=atmega2560 -Os -flto -Wl,--gc-sections $OUT/obj/*.o -o $OUT/fw.elf -lm
avr-objcopy -O ihex -R .eeprom $OUT/fw.elf $OUT/fw.hex
avr-size -C --mcu=atmega2560 $OUT/fw.elf | grep -E "Program|Data"
