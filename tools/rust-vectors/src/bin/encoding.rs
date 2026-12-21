//! Prints the file `rust-vectors.txt` of the encoding helpers: values encoded by the Rust crate
//! `microrti-encoding`, which the tests of the Java client must encode to the same octets
//! (`CrossVectorsTest`). `Cargo.toml` says how to run it.
//!
//! Each vector is built with the dynamic containers of the crate, the counterpart of the elements of the
//! Java API. A vector added here needs its counterpart in `CrossVectorsTest`, which fails until it has one.

use microrti_core::{LogicalTime, LogicalTimeInterval};
use microrti_encoding::*;

/// The version of `microrti-encoding` that `Cargo.toml` pins.
const CRATE_VERSION: &str = "0.7.0";

fn hex(octets: &[u8]) -> String {
    octets.iter().map(|octet| format!("{octet:02x}")).collect::<Vec<_>>().join(" ")
}

fn show(name: &str, element: &dyn DataElement) {
    let octets = element.to_bytes().unwrap_or_else(|error| panic!("{name}: {error}"));
    assert_eq!(element.encoded_length(), Ok(octets.len()), "{name}");
    println!("{}", format!("{name} {} = {}", element.octet_boundary(), hex(&octets)).trim_end());
}

/// A record of an `HLAinteger32BE` and an `HLAoctet`: five octets, octet boundary 4.
fn pair(number: i32, octet: u8) -> HLAfixedRecord {
    HLAfixedRecord::new().with(HLAinteger32BE(number)).with(HLAoctet(octet))
}

/// `HLAoctet` discriminant: 1 selects an `HLAinteger16BE`, 2 an `HLAfloat64BE`, 3 has no alternative.
fn mixed(discriminant: u8, small: i16, big: f64) -> HLAvariantRecord {
    let mut record = HLAvariantRecord::new(HLAoctet(0));
    record.set_variant(HLAoctet(1), HLAinteger16BE(small)).unwrap();
    record.set_variant(HLAoctet(2), HLAfloat64BE(big)).unwrap();
    record.set_empty_variant(HLAoctet(3)).unwrap();
    record.set_discriminant(HLAoctet(discriminant)).unwrap();
    record
}

/// The variant record of the example of IEEE 1516.2-2025, 4.14.10.2.
fn example_4_14_10_2(discriminant: u8, number: i32, first: u8, second: u8) -> HLAvariantRecord {
    let mut record = HLAvariantRecord::new(HLAoctet(0));
    record.set_variant(HLAoctet(1), HLAinteger32BE(number)).unwrap();
    record
        .set_variant(HLAoctet(2), HLAfixedRecord::new().with(HLAoctet(first)).with(HLAoctet(second)))
        .unwrap();
    record.set_discriminant(HLAoctet(discriminant)).unwrap();
    record
}

/// `HLAinteger32BE` discriminant: 0 selects an `HLAboolean`, 3 an `HLAinteger32BE`, 4 an `HLAunicodeString`.
fn server_value(level: i32, passed: bool, rating: i32, agency: &str) -> HLAvariantRecord {
    let mut record = HLAvariantRecord::new(HLAinteger32BE(0));
    record.set_variant(HLAinteger32BE(0), HLAboolean(passed)).unwrap();
    record.set_variant(HLAinteger32BE(3), HLAinteger32BE(rating)).unwrap();
    record.set_variant(HLAinteger32BE(4), HLAunicodeString::new(agency)).unwrap();
    record.set_discriminant(HLAinteger32BE(level)).unwrap();
    record
}

/// `HLAinteger32BE` discriminant: 1 selects an `HLAboolean`, 2 an `HLAinteger32BE`.
fn garnish(discriminant: i32, salt_rim: bool, olives: i32) -> HLAextendableVariantRecord {
    let mut record = HLAextendableVariantRecord::new(HLAinteger32BE(0));
    record.set_variant(HLAinteger32BE(1), HLAboolean(salt_rim)).unwrap();
    record.set_variant(HLAinteger32BE(2), HLAinteger32BE(olives)).unwrap();
    record.set_discriminant(HLAinteger32BE(discriminant)).unwrap();
    record
}

/// `HLAoctet` discriminant: 5 selects an `HLAinteger64BE`, 7 has no alternative, 4 an `HLAunicodeString`.
fn shapes(discriminant: u8, wide: i64, note: &str) -> HLAextendableVariantRecord {
    let mut record = HLAextendableVariantRecord::new(HLAoctet(0));
    record.set_variant(HLAoctet(5), HLAinteger64BE(wide)).unwrap();
    record.set_empty_variant(HLAoctet(7)).unwrap();
    record.set_variant(HLAoctet(4), HLAunicodeString::new(note)).unwrap();
    record.set_discriminant(HLAoctet(discriminant)).unwrap();
    record
}

/// `HLAinteger64BE` discriminant: 1 selects an `HLAinteger16BE`, 2 has no alternative.
fn wide_discriminant(discriminant: i64, number: i16) -> HLAextendableVariantRecord {
    let mut record = HLAextendableVariantRecord::new(HLAinteger64BE(0));
    record.set_variant(HLAinteger64BE(1), HLAinteger16BE(number)).unwrap();
    record.set_empty_variant(HLAinteger64BE(2)).unwrap();
    record.set_discriminant(HLAinteger64BE(discriminant)).unwrap();
    record
}

/// The variant record of the example of IEEE 1516.2-2025, 4.14.10.3.
fn example_4_14_10_3(discriminant: u8, number: f32, first: u8, second: u8) -> HLAextendableVariantRecord {
    let mut record = HLAextendableVariantRecord::new(HLAoctet(0));
    record.set_variant(HLAoctet(1), HLAfloat32LE(number)).unwrap();
    record
        .set_variant(HLAoctet(2), HLAfixedRecord::new().with(HLAoctet(first)).with(HLAoctet(second)))
        .unwrap();
    record.set_discriminant(HLAoctet(discriminant)).unwrap();
    record
}

fn basic_representations() {
    show("octet", &HLAoctet(0xab));
    show("octet_pair_be", &HLAoctetPairBE(0x1234));
    show("octet_pair_le", &HLAoctetPairLE(0x1234));
    show("integer16_be", &HLAinteger16BE(-2));
    show("integer16_le", &HLAinteger16LE(-2));
    show("integer32_be", &HLAinteger32BE(0x0102_0304));
    show("integer32_le", &HLAinteger32LE(0x0102_0304));
    show("integer32_be_min", &HLAinteger32BE(i32::MIN));
    show("integer32_le_min", &HLAinteger32LE(i32::MIN));
    show("integer64_be", &HLAinteger64BE(0x0102_0304_0506_0708));
    show("integer64_le", &HLAinteger64LE(0x0102_0304_0506_0708));
    show("integer64_be_minus_two", &HLAinteger64BE(-2));
    show("integer64_le_minus_two", &HLAinteger64LE(-2));
    show("unsigned_integer16_be", &HLAunsignedInteger16BE(0xfffe));
    show("unsigned_integer16_le", &HLAunsignedInteger16LE(0xfffe));
    show("unsigned_integer32_be", &HLAunsignedInteger32BE(0xdead_beef));
    show("unsigned_integer32_le", &HLAunsignedInteger32LE(0xdead_beef));
    show("unsigned_integer64_be", &HLAunsignedInteger64BE(0xfedc_ba98_7654_3210));
    show("unsigned_integer64_le", &HLAunsignedInteger64LE(0xfedc_ba98_7654_3210));
    show("unsigned_integer64_be_max", &HLAunsignedInteger64BE(u64::MAX));
    show("float32_be", &HLAfloat32BE(-2.5));
    show("float32_le", &HLAfloat32LE(-2.5));
    show("float32_le_nan_with_payload", &HLAfloat32LE(f32::from_bits(0x7fc0_002a)));
    show("float64_be", &HLAfloat64BE(-2.5));
    show("float64_le", &HLAfloat64LE(-2.5));
    show("float64_be_infinity", &HLAfloat64BE(f64::INFINITY));
    show("float64_le_negative_zero", &HLAfloat64LE(-0.0));
    show("float64_be_nan_with_payload", &HLAfloat64BE(f64::from_bits(0x7ff8_0000_0000_002a)));
}

fn simple_datatypes_and_strings() {
    show("ascii_char", &HLAASCIIchar(b'A'));
    show("ascii_char_above_7_bits", &HLAASCIIchar(0xe9));
    show("unicode_char", &HLAunicodeChar(0x20ac));
    show("byte", &HLAbyte(7));
    show("boolean_false", &HLAboolean(false));
    show("boolean_true", &HLAboolean(true));
    show("ascii_string_empty", &HLAASCIIstring::new("").unwrap());
    show("ascii_string", &HLAASCIIstring::new("HLA").unwrap());
    show("unicode_string_empty", &HLAunicodeString::new(""));
    show("unicode_string", &HLAunicodeString::new("H\u{e9}"));
    show("unicode_string_outside_the_bmp", &HLAunicodeString::new("a\u{1f600}"));
    show("unicode_string_with_byte_order_mark", &HLAunicodeString::new("\u{feff}x"));
    show("opaque_data_empty", &HLAopaqueData::new(Vec::<u8>::new()));
    show("opaque_data", &HLAopaqueData::new([1u8, 2, 3]));
}

fn handles_and_times() {
    show("federate_handle", &HLAfederateHandle::new([0u8, 0, 0, 7]));
    show("object_class_handle", &HLAobjectClassHandle::new([0u8, 0, 0, 7]));
    show("interaction_class_handle", &HLAinteractionClassHandle::new([0u8, 0, 0, 7]));
    show("object_instance_handle", &HLAobjectInstanceHandle::new([1u8, 2, 3, 4, 5, 6, 7, 8]));
    show("attribute_handle", &HLAattributeHandle::new([0u8, 0, 0, 7]));
    show("parameter_handle", &HLAparameterHandle::new([0u8, 0, 0, 7]));
    show("dimension_handle", &HLAdimensionHandle::new([0u8, 0, 0, 7]));
    show("message_retraction_handle", &HLAmessageRetractionHandle::new([0xaau8, 0xbb, 0xcc]));
    show("region_handle", &HLAregionHandle::new([1u8, 2, 3, 4, 5, 6, 7, 8]));
    show("transportation_type_handle", &HLAtransportationTypeHandle::new([0u8, 0, 0, 7]));
    show("federate_handle_without_value", &HLAfederateHandle::default());
    show("logical_time_integer", &HLAlogicalTime::from_time(LogicalTime::Integer64(5)));
    show("logical_time_float", &HLAlogicalTime::from_time(LogicalTime::Float64(1.0)));
    show("logical_time_not_defined", &HLAlogicalTime::default());
    show(
        "logical_time_interval_integer",
        &HLAlogicalTimeInterval::from_interval(LogicalTimeInterval::Integer64(-3)),
    );
    show(
        "logical_time_interval_float",
        &HLAlogicalTimeInterval::from_interval(LogicalTimeInterval::Float64(0.5)),
    );
    show("logical_time_interval_not_defined", &HLAlogicalTimeInterval::default());
    // The MOM datatype HLAinteractionSubList: an array of records of a handle and a boolean.
    let subscription = |class: &[u8], active: bool| {
        HLAfixedRecord::new().with(HLAinteractionClassHandle::new(class)).with(HLAboolean(active))
    };
    show(
        "interaction_subscription_list",
        &HLAvariableArray::from_elements(
            subscription(&[], false),
            [subscription(&[0, 0, 0, 9], true), subscription(&[0, 0, 0, 0x0a, 0x0b], false)],
        )
        .unwrap(),
    );
}

fn arrays_and_fixed_records() {
    show(
        "fixed_array_integer16",
        &HLAfixedArray::from_elements(
            HLAinteger16BE(0),
            [HLAinteger16BE(1), HLAinteger16BE(2), HLAinteger16BE(3)],
        )
        .unwrap(),
    );
    show(
        "fixed_array_example_4_14_10_4",
        &HLAfixedArray::from_elements(pair(0, 0), [pair(5, 0xaa), pair(6, 0xbb)]).unwrap(),
    );
    show("fixed_array_of_octets_empty", &HLAfixedArray::new(HLAoctet(0), 0));
    show("fixed_array_of_float64_empty", &HLAfixedArray::new(HLAfloat64BE(0.0), 0));
    show("variable_array_integer64", &HLAvariableArray::of([HLAinteger64BE(1), HLAinteger64BE(2)]));
    show("variable_array_example_4_14_10_5", &HLAvariableArray::of([HLAfloat64BE(1.0)]));
    show("variable_array_octets", &HLAvariableArray::of([HLAoctet(1), HLAoctet(2), HLAoctet(3)]));
    show("variable_array_integer16", &HLAvariableArray::of([HLAinteger16BE(1), HLAinteger16BE(2)]));
    show(
        "variable_array_of_records",
        &HLAvariableArray::from_elements(pair(0, 0), [pair(5, 0xaa), pair(6, 0xbb)]).unwrap(),
    );
    show(
        "variable_array_of_variable_arrays",
        &HLAvariableArray::from_elements(
            HLAvariableArray::new(HLAoctet(0)),
            [HLAvariableArray::of([HLAoctet(1)]), HLAvariableArray::of([HLAoctet(2), HLAoctet(3)])],
        )
        .unwrap(),
    );
    show(
        "variable_array_of_strings",
        &HLAvariableArray::of([HLAunicodeString::new("a"), HLAunicodeString::new("bc")]),
    );
    show(
        "variable_array_of_ascii_strings",
        &HLAvariableArray::of(["abc", "", "d"].map(|text| HLAASCIIstring::new(text).unwrap())),
    );
    show(
        "variable_array_of_wide_arrays",
        &HLAvariableArray::from_elements(
            HLAvariableArray::new(HLAinteger64BE(0)),
            [HLAvariableArray::of([HLAinteger64BE(9)]), HLAvariableArray::new(HLAinteger64BE(0))],
        )
        .unwrap(),
    );
    show("variable_array_integer64_empty", &HLAvariableArray::new(HLAinteger64BE(0)));
    show("variable_array_octets_empty", &HLAvariableArray::new(HLAoctet(0)));

    show(
        "fixed_record_example_4_14_10_1",
        &HLAfixedRecord::new().with(HLAoctet(0xaa)).with(HLAboolean(true)).with(HLAfloat64BE(1.0)),
    );
    show(
        "fixed_record_example_4_14_10_1_reversed",
        &HLAfixedRecord::new().with(HLAfloat64BE(1.0)).with(HLAboolean(true)).with(HLAoctet(0xaa)),
    );
    show(
        "fixed_record_octet_then_integer32",
        &HLAfixedRecord::new().with(HLAoctet(0xaa)).with(HLAinteger32BE(5)),
    );
    show("fixed_record_integer32_then_octet", &pair(5, 0xaa));
    show(
        "fixed_record_of_four_sizes",
        &HLAfixedRecord::new()
            .with(HLAoctet(1))
            .with(HLAinteger16BE(0x0203))
            .with(HLAoctet(4))
            .with(HLAinteger64BE(5)),
    );
    show("fixed_record_empty", &HLAfixedRecord::new());
    show(
        "fixed_record_nested",
        &HLAfixedRecord::new()
            .with(HLAoctet(1))
            .with(HLAfixedRecord::new().with(HLAinteger16BE(0x0203)).with(HLAfloat64BE(1.0)))
            .with(HLAvariableArray::of([HLAinteger16BE(1), HLAinteger16BE(2)])),
    );
    show(
        "fixed_record_of_many_datatypes",
        &HLAfixedRecord::new()
            .with(HLAfloat64LE(1.0))
            .with(HLAvariableArray::of([HLAunsignedInteger16LE(0x0102), HLAunsignedInteger16LE(0x0304)]))
            .with(
                HLAfixedArray::from_elements(HLAfloat32BE(0.0), [HLAfloat32BE(1.0), HLAfloat32BE(2.0)])
                    .unwrap(),
            )
            .with(HLAboolean(true))
            .with(HLAopaqueData::new([9u8, 8, 7]))
            .with(HLAunicodeString::new("z")),
    );
    show(
        "fixed_record_empty_array_then_octet",
        &HLAfixedRecord::new().with(HLAvariableArray::new(HLAinteger64BE(0))).with(HLAoctet(7)),
    );
    show(
        "fixed_record_array_then_octet",
        &HLAfixedRecord::new().with(HLAvariableArray::of([HLAinteger64BE(9)])).with(HLAoctet(7)),
    );
    show(
        "fixed_record_octet_then_empty_array",
        &HLAfixedRecord::new().with(HLAoctet(7)).with(HLAvariableArray::new(HLAfloat64BE(0.0))),
    );
    show(
        "fixed_record_octet_empty_fixed_array_octet",
        &HLAfixedRecord::new()
            .with(HLAoctet(7))
            .with(HLAfixedArray::new(HLAfloat64BE(0.0), 0))
            .with(HLAoctet(8)),
    );
}

fn variant_records() {
    show("variant_record_example_4_14_10_2_integer", &example_4_14_10_2(1, 0x0102_0304, 0, 0));
    show("variant_record_example_4_14_10_2_record", &example_4_14_10_2(2, 0, 0xaa, 0xbb));
    show("variant_record_small_alternative", &mixed(1, 0x0102, 0.0));
    show("variant_record_big_alternative", &mixed(2, 0, 1.0));
    show("variant_record_without_alternative", &mixed(3, 0, 0.0));
    show("variant_record_then_octet", &HLAfixedRecord::new().with(mixed(1, 0x0102, 0.0)).with(HLAoctet(9)));
    show(
        "variant_record_without_alternative_then_octet",
        &HLAfixedRecord::new().with(mixed(3, 0, 0.0)).with(HLAoctet(9)),
    );
    show(
        "variable_array_of_variant_records",
        &HLAvariableArray::from_elements(mixed(1, 0, 0.0), [mixed(3, 0, 0.0), mixed(1, 5, 0.0)]).unwrap(),
    );
    show("variant_record_boolean_alternative", &server_value(0, true, 0, ""));
    show("variant_record_integer_alternative", &server_value(3, false, 2, ""));
    show("variant_record_string_alternative", &server_value(4, false, 0, "Ab"));
    let mut outer = HLAvariantRecord::new(HLAinteger16BE(7));
    outer.set_variant(HLAinteger16BE(7), mixed(2, 0, 1.0)).unwrap();
    show("variant_record_in_variant_record", &outer);
    let mut outer = HLAvariantRecord::new(HLAinteger16BE(7));
    outer.set_variant(HLAinteger16BE(7), mixed(3, 0, 0.0)).unwrap();
    show("variant_record_without_alternative_in_variant_record", &outer);
    let mut wide = HLAvariantRecord::new(HLAfloat64BE(0.0));
    wide.set_variant(HLAfloat64BE(0.0), HLAoctet(5)).unwrap();
    show("variant_record_with_wide_discriminant", &wide);
}

fn extendable_variant_records() {
    show("extendable_example_4_14_10_3_float", &example_4_14_10_3(1, 1.0, 0, 0));
    show("extendable_example_4_14_10_3_record", &example_4_14_10_3(2, 0.0, 0xaa, 0xbb));
    show("extendable_boolean_alternative", &garnish(1, true, 0));
    show("extendable_integer_alternative", &garnish(2, false, 3));
    show("extendable_wide_alternative", &shapes(5, 1, ""));
    show("extendable_without_alternative", &shapes(7, 0, ""));
    show("extendable_string_alternative", &shapes(4, 0, "ab"));
    show("extendable_wide_discriminant", &wide_discriminant(1, 7));
    show("extendable_wide_discriminant_without_alternative", &wide_discriminant(2, 0));
    show(
        "extendable_in_record",
        &HLAfixedRecord::new().with(HLAoctet(4)).with(garnish(2, false, 3)).with(HLAoctet(9)),
    );
    show(
        "extendable_wide_discriminant_without_alternative_then_octet",
        &HLAfixedRecord::new().with(wide_discriminant(2, 0)).with(HLAoctet(9)),
    );
    show(
        "variable_array_of_extendable",
        &HLAvariableArray::from_elements(garnish(1, false, 0), [garnish(1, false, 0), garnish(2, false, 3)])
            .unwrap(),
    );
    let mut record = HLAextendableVariantRecord::new(HLAoctet(1));
    record
        .set_variant(HLAoctet(1), HLAfixedRecord::new().with(HLAoctet(0xaa)).with(HLAinteger64BE(5)))
        .unwrap();
    show("extendable_record_alternative", &record);
    let mut outer = HLAextendableVariantRecord::new(HLAoctet(9));
    outer.set_variant(HLAoctet(9), garnish(2, false, 3)).unwrap();
    show("extendable_in_extendable", &outer);
    let mut outer = HLAvariantRecord::new(HLAoctet(9));
    outer.set_variant(HLAoctet(9), garnish(2, false, 3)).unwrap();
    show("extendable_in_variant_record", &outer);
    // Octets received for an enumerator without alternative here are passed on.
    let mut passing = shapes(5, 0, "");
    passing.decode_slice_strict(&[7, 0, 0, 0, 0, 0, 0, 2, 1, 2]).unwrap();
    show("extendable_octets_passed_on", &passing);
}

fn main() {
    println!(
        "# Encodings made by the Rust crate microrti-encoding {CRATE_VERSION}, to which the Java elements are"
    );
    println!("# compared octet for octet (CrossVectorsTest).");
    println!("#");
    println!(
        "# Printed by the program `encoding` of tools/rust-vectors. Make the file again instead of editing"
    );
    println!("# it: tools/rust-vectors/Cargo.toml says how.");
    println!("#");
    println!("# One vector per line: name, octet boundary, \"=\", the octets in hexadecimal.");
    basic_representations();
    simple_datatypes_and_strings();
    handles_and_times();
    arrays_and_fixed_records();
    variant_records();
    extendable_variant_records();
}
