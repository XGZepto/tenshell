package dev.tenshell.calc

/** The converter's units. [size] is one of the unit in the base unit, and [zero] moves the zero point of a temperature. */
object Units {
    class Of(val name: String, val sign: String, val size: Double, val zero: Double = 0.0)
    class Kind(val name: String, val units: List<Of>)

    fun convert(n: Double, from: Of, to: Of) = (n + from.zero) * from.size / to.size - to.zero

    val all = listOf(
        Kind("Angle", listOf(Of("Degrees", "°", 1.0), Of("Radians", "rad", 180.0 / Math.PI), Of("Gradians", "grad", 0.9))),
        Kind("Area", listOf(Of("Acres", "acres", 4046.8564224), Of("Hectares", "hectares", 10000.0), Of("Square cm", "cm²", 0.0001), Of("Square feet", "sq ft", 0.09290304), Of("Square inches", "sq in", 0.00064516), Of("Square km", "km²", 1000000.0), Of("Square meters", "m²", 1.0), Of("Square miles", "sq mi", 2589988.110336), Of("Square mm", "mm²", 0.000001), Of("Square yards", "sq yd", 0.83612736))),
        Kind("Data", listOf(Of("Bits", "bits", 1.0), Of("Bytes", "bytes", 8.0), Of("Kilobits", "kilobits", 1024.0), Of("Kilobytes", "kilobytes", 8192.0), Of("Megabits", "megabits", 1048576.0), Of("Megabytes", "megabytes", 8388608.0), Of("Gigabits", "gigabits", 1073741824.0), Of("Gigabytes", "gigabytes", 8589934592.0), Of("Terabits", "terabits", 1099511627776.0), Of("Terabytes", "terabytes", 8796093022208.0))),
        Kind("Energy", listOf(Of("BTU", "BTU", 1055.05585262), Of("Calories", "cal", 4.1868), Of("Ergs", "ergs", 1e-7), Of("Foot-pounds", "ft lbf", 1.3558179483314004), Of("Joules", "J", 1.0), Of("Kilocalories", "kcal", 4186.8), Of("Kilowatt hours", "kWh", 3600000.0), Of("Newton meters", "Nm", 1.0), Of("Watt hours", "Wh", 3600.0))),
        Kind("Fuel economy", listOf(Of("km per gallon (US)", "km/gal (US)", 1.0 / 3.785411784), Of("km per liter", "km/L", 1.0), Of("Miles per gallon (Imp)", "mi/gal (Imp)", 1.609344 / 4.54609), Of("Miles per gallon (US)", "mi/gal (US)", 1.609344 / 3.785411784))),
        Kind("Length", listOf(Of("Centimeters", "cm", 0.01), Of("Feet", "ft", 0.3048), Of("Inches", "in", 0.0254), Of("Kilometers", "km", 1000.0), Of("Meters", "m", 1.0), Of("Miles", "mi", 1609.344), Of("Millimeters", "mm", 0.001), Of("Yards", "yd", 0.9144))),
        Kind("Power", listOf(Of("BTU per minute", "BTU/m", 1055.05585262 / 60.0), Of("Foot-pounds per minute", "ft lbf/m", 1.3558179483314004 / 60.0), Of("Foot-pounds per second", "ft lbf/s", 1.3558179483314004), Of("Horsepower", "hp (I)", 745.6998715822702), Of("Horsepower (metric)", "hp (M)", 735.49875), Of("Kilowatts", "kW", 1000.0), Of("Newton meters per second", "Nm/s", 1.0), Of("Watts", "W", 1.0))),
        Kind("Pressure", listOf(Of("Atmospheres", "atm", 101325.0), Of("Bar", "bar", 100000.0), Of("Inches of mercury", "in Hg", 3386.389), Of("kgf per square cm", "kgf/cm²", 98066.5), Of("mm of mercury", "mm Hg", 133.322387415), Of("Pascals", "Pa", 1.0), Of("Pounds per square foot", "psf", 47.88025898033584), Of("Pounds per square inch", "psi", 6894.757293168361))),
        Kind("Speed", listOf(Of("Feet per second", "fps", 0.3048), Of("Kilometers per hour", "km/h", 1.0 / 3.6), Of("Knots", "knots", 1852.0 / 3600.0), Of("Meters per second", "m/s", 1.0), Of("Miles per hour", "mi/h", 0.44704))),
        Kind("Temperature", listOf(Of("Celsius", "°C", 1.0, 273.15), Of("Fahrenheit", "°F", 5.0 / 9.0, 459.67), Of("Kelvin", "K", 1.0), Of("Rankine", "°R", 5.0 / 9.0))),
        Kind("Time", listOf(Of("Nanoseconds", "ns", 1e-9), Of("Microseconds", "µs", 1e-6), Of("Milliseconds", "ms", 0.001), Of("Seconds", "sec", 1.0), Of("Minutes", "min", 60.0), Of("Hours", "hr", 3600.0), Of("Days", "days", 86400.0), Of("Weeks", "weeks", 604800.0), Of("Years", "years", 31536000.0))),
        Kind("Volume", listOf(Of("Cubic cm", "cm³", 0.001), Of("Cubic feet", "cu ft", 28.316846592), Of("Cubic inches", "cu in", 0.016387064), Of("Cubic meters", "m³", 1000.0), Of("Cups", "cups", 0.25), Of("Fluid ounces (Imp)", "fl oz (Imp)", 0.0284130625), Of("Fluid ounces (US)", "fl oz (US)", 0.0295735295625), Of("Gallons (Imp)", "gal (Imp)", 4.54609), Of("Gallons (US)", "gal (US)", 3.785411784), Of("Liters", "L", 1.0), Of("Pints (Imp)", "pt (Imp)", 0.56826125), Of("Pints (US)", "pt (US)", 0.473176473), Of("Quarts (Imp)", "qt (Imp)", 1.1365225), Of("Quarts (US)", "qt (US)", 0.946352946), Of("Tablespoons", "tbsp", 0.015), Of("Teaspoons", "tsp", 0.005))),
        Kind("Weight", listOf(Of("Grams", "g", 0.001), Of("Kilograms", "kg", 1.0), Of("Milligrams", "mg", 0.000001), Of("Ounces", "oz", 0.028349523125), Of("Pounds", "lb", 0.45359237), Of("Stones", "st", 6.35029318))),
    )
}
