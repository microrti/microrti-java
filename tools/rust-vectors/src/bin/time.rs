//! Prints the file `rust-vectors.txt` of the logical times: what the Rust crate `microrti-core` answers for
//! the operations of the standardized logical time types, one line per case. The Java tests of
//! `org.microrti.internal.time` replay the lines (`RustVectorsTest`). `Cargo.toml` says how to run it.

use std::cmp::Ordering;

use microrti_core::{LogicalTime, LogicalTimeInterval, RtiResult, TimeKind};

/// The version of `microrti-core` that `Cargo.toml` pins.
const CRATE_VERSION: &str = "0.7.0";

fn hex(bytes: &[u8]) -> String {
    bytes.iter().map(|byte| format!("{byte:02x}")).collect()
}

fn time(outcome: RtiResult<LogicalTime>) -> String {
    match outcome {
        Ok(time) => hex(&time.encode()),
        Err(error) => error.kind.name().to_owned(),
    }
}

fn interval(outcome: RtiResult<LogicalTimeInterval>) -> String {
    match outcome {
        Ok(interval) => hex(&interval.encode()),
        Err(error) => error.kind.name().to_owned(),
    }
}

fn order(ordering: Ordering) -> &'static str {
    match ordering {
        Ordering::Less => "less",
        Ordering::Equal => "equal",
        Ordering::Greater => "greater",
    }
}

fn emit(kind: TimeKind, times: &[u64], intervals: &[u64]) {
    let name = kind.name();
    println!("{name} initial = {}", hex(&kind.initial().encode()));
    println!("{name} final = {}", hex(&kind.final_time().encode()));
    println!("{name} zero = {}", hex(&kind.zero().encode()));
    println!("{name} epsilon = {}", hex(&kind.epsilon().encode()));

    // Every operand, then NaN in several encodings (plain numbers for the integer type), then inputs
    // that are too short.
    let mut inputs: Vec<Vec<u8>> = Vec::new();
    for bits in times.iter().chain(intervals) {
        let raw = bits.to_be_bytes().to_vec();
        if !inputs.contains(&raw) {
            inputs.push(raw);
        }
    }
    for bits in
        [0x7ff8_0000_0000_0000_u64, 0x7ff0_0000_0000_0001, 0xfff8_0000_0000_0000, 0xffff_ffff_ffff_ffff]
    {
        let raw = bits.to_be_bytes().to_vec();
        if !inputs.contains(&raw) {
            inputs.push(raw);
        }
    }
    inputs.push(vec![0x01]);
    inputs.push(vec![0x01, 0x02, 0x03]);
    inputs.push(vec![0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07]);
    for raw in &inputs {
        println!("{name} decode-time {} = {}", hex(raw), time(kind.decode_time(raw)));
        println!("{name} decode-interval {} = {}", hex(raw), interval(kind.decode_interval(raw)));
    }

    let times: Vec<LogicalTime> =
        times.iter().map(|bits| kind.decode_time(&bits.to_be_bytes()).expect("an operand decodes")).collect();
    let intervals: Vec<LogicalTimeInterval> = intervals
        .iter()
        .map(|bits| kind.decode_interval(&bits.to_be_bytes()).expect("an operand decodes"))
        .collect();

    for t in &times {
        println!("{name} time-is-initial {} = {}", hex(&t.encode()), t.is_initial());
        println!("{name} time-is-final {} = {}", hex(&t.encode()), t.is_final());
    }
    for i in &intervals {
        println!("{name} interval-is-zero {} = {}", hex(&i.encode()), i.is_zero());
        println!("{name} interval-is-epsilon {} = {}", hex(&i.encode()), i.is_epsilon());
    }
    for t in &times {
        for i in &intervals {
            let operands = format!("{} {}", hex(&t.encode()), hex(&i.encode()));
            println!("{name} time-add {operands} = {}", time(t.checked_add(*i)));
            println!("{name} time-subtract {operands} = {}", time(t.checked_sub(*i)));
        }
    }
    for a in &times {
        for b in &times {
            let operands = format!("{} {}", hex(&a.encode()), hex(&b.encode()));
            println!("{name} time-distance {operands} = {}", interval(a.distance(*b)));
            println!("{name} time-compare {operands} = {}", order(a.cmp(b)));
        }
    }
    for a in &intervals {
        for b in &intervals {
            let operands = format!("{} {}", hex(&a.encode()), hex(&b.encode()));
            println!("{name} interval-add {operands} = {}", interval(a.checked_add(*b)));
            println!("{name} interval-subtract {operands} = {}", interval(a.checked_sub(*b)));
            println!("{name} interval-compare {operands} = {}", order(a.cmp(b)));
        }
    }
}

fn main() {
    println!(
        "# Cross vectors of the standardized logical time types: what the MicroRTI Rust client answers."
    );
    println!("#");
    println!(
        "# Printed by the program `time` of tools/rust-vectors, which calls the Rust crate microrti-core"
    );
    println!(
        "# {CRATE_VERSION} on the operands below, taken two by two: TimeKind::decode_time and decode_interval,"
    );
    println!("# LogicalTime::checked_add, checked_sub, distance, cmp, is_initial and is_final,");
    println!(
        "# LogicalTimeInterval::checked_add, checked_sub, cmp, is_zero and is_epsilon. Make the file again"
    );
    println!("# instead of editing it: tools/rust-vectors/Cargo.toml says how.");
    println!("#");
    println!("# <representation> <operation> <operands> = <outcome>");
    println!(
        "# An operand is an encoded value in hexadecimal. An outcome is an encoded value, true, false, less,"
    );
    println!("# equal, greater, or the name of the exception.");

    let integer = |values: &[i64]| values.iter().map(|value| *value as u64).collect::<Vec<u64>>();
    let float = |values: &[f64]| values.iter().map(|value| value.to_bits()).collect::<Vec<u64>>();

    emit(
        TimeKind::Integer64,
        &integer(&[0, 1, -1, 42, i64::MAX - 1, i64::MAX, i64::MIN, 0x0102_0304_0506_0708]),
        &integer(&[0, 1, -1, 7, i64::MAX, i64::MIN, 0x0102_0304_0506_0708]),
    );
    emit(
        TimeKind::Float64,
        &float(&[
            0.0,
            -0.0,
            f64::from_bits(1),
            1.0,
            -1.0,
            0.1,
            1.0e9,
            9_007_199_254_740_992.0,
            f64::MAX,
            -f64::MAX,
            f64::INFINITY,
            f64::NEG_INFINITY,
        ]),
        &float(&[
            0.0,
            -0.0,
            f64::from_bits(1),
            -f64::from_bits(1),
            1.0,
            -1.0,
            0.2,
            1.0e-17,
            1.0e9,
            f64::MAX,
            -f64::MAX,
            f64::INFINITY,
        ]),
    );
}
