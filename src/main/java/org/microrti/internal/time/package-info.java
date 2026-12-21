/**
 * The two standardized logical time types of IEEE 1516.1-2025 (12.4): {@code HLAinteger64Time} and
 * {@code HLAfloat64Time}, each with its time, its interval and its factory, in plain Java.
 *
 * <p>A federate reaches them through the standard interfaces of {@code hla.rti1516_2025.time}: the two
 * factories are services of {@code LogicalTimeFactory} (12.11.6.24.1), found by
 * {@code LogicalTimeFactoryFactory}. The values are immutable and serializable.
 *
 * <p>The encoded form (8 bytes, big endian) and the results of the arithmetic are those of the MicroRTI
 * Rust client: the standard values of Table 21, {@code IllegalTimeArithmetic} for an integer that does
 * not fit in 64 bits or a double that is not finite, a NaN refused everywhere, infinite and negative
 * values accepted, {@code -0.0} equal to {@code 0.0} with its sign kept in the bytes, and the rule of
 * 12.4.2 applied to any interval, not only to epsilon: a time plus or minus an interval that is not zero
 * is never the same time.
 *
 * <p>Where the standard says nothing, or less than an implementation needs:
 * <ul>
 * <li>The standard interfaces declare no exception for {@code distance}, {@code makeTime(double)} and
 * {@code makeInterval(double)}, though a distance may not fit and a NaN is not a value. These fail
 * with an unchecked exception whose cause is the standard one: {@code ArithmeticException} caused by
 * {@code IllegalTimeArithmetic}, {@code IllegalArgumentException} caused by {@code InvalidLogicalTime}
 * or {@code InvalidLogicalTimeInterval}.</li>
 * <li>An interval plus or minus an interval follows the comment of {@code LogicalTimeInterval} in the
 * standard interface: an operand that is not zero changes the result. The rule of 12.4.2 is therefore
 * applied to intervals too. This is the one place where the result differs from the Rust client,
 * which returns the rounded sum.</li>
 * <li>{@code toString} (12.3 asks for a printable form) is the decimal number for the integer type and
 * {@code Double.toString} for the float type.</li>
 * <li>Decoding reads the 8 bytes at the offset and ignores what follows; a buffer that does not hold
 * them is {@code CouldNotDecode}, a buffer too short to encode into is {@code CouldNotEncode}.</li>
 * <li>A {@code null} argument is a {@code NullPointerException}.</li>
 * <li>{@code equals} holds between two values of these classes only; the operations take any
 * implementation of the standard interface as their operand.</li>
 * <li>12.11.2 names the provider configuration file without the {@code time} package. The file is
 * named after the interface, {@code hla.rti1516_2025.time.LogicalTimeFactory}, as the service loader
 * of {@code LogicalTimeFactoryFactory} requires.</li>
 * </ul>
 */
package org.microrti.internal.time;
