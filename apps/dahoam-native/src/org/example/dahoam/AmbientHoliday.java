package org.example.dahoam;

import java.time.LocalDate;

/** Holiday windows in the same local date as the screensaver clock. */
enum AmbientHoliday {
    CHRISTMAS("holiday_christmas"),
    NEW_YEAR_EVE("holiday_new_year_eve"),
    NEW_YEAR("holiday_new_year"),
    EASTER("holiday_easter");

    final String field;

    AmbientHoliday(String field) {
        this.field=field;
    }

    static AmbientHoliday on(LocalDate date) {
        int month=date.getMonthValue(), day=date.getDayOfMonth();
        if (month==12 && day>=24 && day<=26) return CHRISTMAS;
        if (month==12 && day==31) return NEW_YEAR_EVE;
        if (month==1 && day==1) return NEW_YEAR;
        if (month==3 || month==4) {
            LocalDate sunday=easterSunday(date.getYear());
            if (date.equals(sunday) || date.equals(sunday.plusDays(1))) return EASTER;
        }
        return null;
    }

    // Meeus/Jones/Butcher algorithm for Gregorian Easter.
    private static LocalDate easterSunday(int year) {
        int a=year%19, b=year/100, c=year%100;
        int d=b/4, e=b%4, f=(b+8)/25, g=(b-f+1)/3;
        int h=(19*a+b-d-g+15)%30;
        int i=c/4, k=c%4, l=(32+2*e+2*i-h-k)%7;
        int m=(a+11*h+22*l)/451;
        int n=h+l-7*m+114;
        return LocalDate.of(year,n/31,n%31+1);
    }
}
