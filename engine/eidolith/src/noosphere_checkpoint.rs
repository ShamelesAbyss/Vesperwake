//! Opt-in versioned checkpoint envelope and ordered replay log for EIDOLITH.
//!
//! The envelope does not define game state. Consumers choose a schema ID and
//! encode **all** state required to continue their simulation in sections
//! (including nondeterministic inputs, scheduler state, RNG, and counters as
//! applicable). It does not extend or reinterpret any older save formats.
//!
//! ENCP v1 is little-endian:
//! - Header: magic[4], version:u16, flags:u16 (0), schema:u64, seed:u64,
//!   checkpoint tick:u64, section count:u32, input count:u32, body bytes:u32,
//!   CRC-32 of header[0..44] and the body:u32.
//! - Sections: kind:u32, shard:u32, length:u32, data[length]. Strictly ascending
//!   (kind, shard); kind 0 and empty sections are not valid.
//! - Inputs: tick:u64, opcode:u16, flags:u16 (0), length:u32, data[length].
//!   All ticks follow the checkpoint tick and are nondecreasing. Same-tick
//!   inputs are applied in their existing byte order. Opcode 0 is reserved.
//!
//! CRC protects against accidental corruption, not intentional modification nor
//! semantic nonsense in opaque records. Consumers still must validate sections
//! and inputs against their schema before replacing live state.

const MAGIC: &[u8; 4] = b"ENCP";
pub const FORMAT_VERSION: u16 = 1;
const HEADER_BYTES: usize = 48;
const CHECKSUM_OFFSET: usize = 44;
const SECTION_HEADER_BYTES: usize = 12;
const INPUT_HEADER_BYTES: usize = 16;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Limits {
    pub bytes: usize,
    pub sections: usize,
    pub inputs: usize,
    pub section_bytes: usize,
    pub input_bytes: usize,
    /// Maximum advance of the last input relative to the saved tick, even if
    /// a hostile archive contains very few input records.
    pub replay_ticks: u64,
}

impl Limits {
    pub const HARD: Self = Self {
        bytes: 32 * 1024 * 1024,
        sections: 65_536,
        inputs: 1_000_000,
        section_bytes: 2 * 1024 * 1024,
        input_bytes: 16 * 1024,
        replay_ticks: 1_000_000,
    };

    fn valid(self) -> bool {
        self.bytes >= HEADER_BYTES && self.bytes <= Self::HARD.bytes
            && self.sections <= Self::HARD.sections
            && self.inputs <= Self::HARD.inputs
            && self.section_bytes <= Self::HARD.section_bytes
            && self.input_bytes <= Self::HARD.input_bytes
            && self.replay_ticks <= Self::HARD.replay_ticks
    }
}

impl Default for Limits {
    fn default() -> Self {
        Self {
            bytes: 8 * 1024 * 1024,
            sections: 4096,
            inputs: 65_536,
            section_bytes: 512 * 1024,
            input_bytes: 4096,
            replay_ticks: 60_000,
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Header {
    pub schema: u64,
    pub world_seed: u64,
    pub checkpoint_tick: u64,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord)]
pub struct SectionKey {
    pub kind: u32,
    pub shard: u32,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Section<'a> {
    pub key: SectionKey,
    pub bytes: &'a [u8],
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Input<'a> {
    pub tick: u64,
    pub opcode: u16,
    pub bytes: &'a [u8],
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Error {
    InvalidLimits,
    TooLarge,
    InvalidFormat,
    UnsupportedVersion,
    WrongSchema,
    Checksum,
    SectionOrder,
    InvalidSection,
    InputOrder,
    InvalidInput,
    ReplaySpan,
}

fn validate_header(header: Header, expected_schema: u64, limits: Limits) -> Result<(), Error> {
    if !limits.valid() {
        return Err(Error::InvalidLimits);
    }
    if header.schema == 0 || header.schema != expected_schema {
        return Err(Error::WrongSchema);
    }
    Ok(())
}

fn next_size(current: usize, len: usize, over: usize, limits: Limits) -> Result<usize, Error> {
    current
        .checked_add(over)
        .and_then(|size| size.checked_add(len))
        .filter(|&size| size <= limits.bytes)
        .ok_or(Error::TooLarge)
}

fn check_section(
    item: Section<'_>,
    last: &mut Option<SectionKey>,
    limits: Limits,
) -> Result<(), Error> {
    if item.key.kind == 0 || item.bytes.is_empty() {
        return Err(Error::InvalidSection);
    }
    if item.bytes.len() > limits.section_bytes {
        return Err(Error::TooLarge);
    }
    if last.map_or(false, |key| key >= item.key) {
        return Err(Error::SectionOrder);
    }
    *last = Some(item.key);
    Ok(())
}

fn check_input(
    item: Input<'_>,
    last: &mut u64,
    first: u64,
    limits: Limits,
) -> Result<(), Error> {
    if item.opcode == 0 {
        return Err(Error::InvalidInput);
    }
    if item.bytes.len() > limits.input_bytes {
        return Err(Error::TooLarge);
    }
    if item.tick <= first || item.tick < *last {
        return Err(Error::InputOrder);
    }
    if item.tick - first > limits.replay_ticks {
        return Err(Error::ReplaySpan);
    }
    *last = item.tick;
    Ok(())
}

/// Encode canonical pre-sorted sections and a chronological input stream.
/// No allocation is performed until the complete size and ordering preflight
/// succeeds. File/directory durability and atomic replacement are host duties.
pub fn encode(
    header: Header,
    sections: &[Section<'_>],
    inputs: &[Input<'_>],
    limits: Limits,
) -> Result<Vec<u8>, Error> {
    validate_header(header, header.schema, limits)?;
    if sections.len() > limits.sections || inputs.len() > limits.inputs {
        return Err(Error::TooLarge);
    }

    let mut size = HEADER_BYTES;
    let mut key = None;
    for &section in sections {
        check_section(section, &mut key, limits)?;
        size = next_size(size, section.bytes.len(), SECTION_HEADER_BYTES, limits)?;
    }
    let mut tick = header.checkpoint_tick;
    for &input in inputs {
        check_input(input, &mut tick, header.checkpoint_tick, limits)?;
        size = next_size(size, input.bytes.len(), INPUT_HEADER_BYTES, limits)?;
    }

    let mut output = Vec::new();
    output.try_reserve_exact(size).map_err(|_| Error::TooLarge)?;
    output.extend_from_slice(MAGIC);
    output.extend_from_slice(&FORMAT_VERSION.to_le_bytes());
    output.extend_from_slice(&0u16.to_le_bytes());
    output.extend_from_slice(&header.schema.to_le_bytes());
    output.extend_from_slice(&header.world_seed.to_le_bytes());
    output.extend_from_slice(&header.checkpoint_tick.to_le_bytes());
    output.extend_from_slice(&(sections.len() as u32).to_le_bytes());
    output.extend_from_slice(&(inputs.len() as u32).to_le_bytes());
    output.extend_from_slice(&((size - HEADER_BYTES) as u32).to_le_bytes());
    output.extend_from_slice(&0u32.to_le_bytes());
    for section in sections {
        output.extend_from_slice(&section.key.kind.to_le_bytes());
        output.extend_from_slice(&section.key.shard.to_le_bytes());
        output.extend_from_slice(&(section.bytes.len() as u32).to_le_bytes());
        output.extend_from_slice(section.bytes);
    }
    for input in inputs {
        output.extend_from_slice(&input.tick.to_le_bytes());
        output.extend_from_slice(&input.opcode.to_le_bytes());
        output.extend_from_slice(&0u16.to_le_bytes());
        output.extend_from_slice(&(input.bytes.len() as u32).to_le_bytes());
        output.extend_from_slice(input.bytes);
    }
    let checksum = crc_segments(&output[..CHECKSUM_OFFSET], &output[HEADER_BYTES..]);
    output[CHECKSUM_OFFSET..HEADER_BYTES].copy_from_slice(&checksum.to_le_bytes());
    Ok(output)
}

/// Borrowed, fully validated framing of an engine checkpoint. No payload
/// copy or auxiliary record table is allocated when opening it.
#[derive(Debug)]
pub struct Checkpoint<'a> {
    header: Header,
    sections_bytes: &'a [u8],
    inputs_bytes: &'a [u8],
    sections_count: usize,
    inputs_count: usize,
}

impl<'a> Checkpoint<'a> {
    pub fn open(bytes: &'a [u8], schema: u64, limits: Limits) -> Result<Self, Error> {
        if !limits.valid() {
            return Err(Error::InvalidLimits);
        }
        if bytes.len() > limits.bytes {
            return Err(Error::TooLarge);
        }
        if bytes.len() < HEADER_BYTES || &bytes[..4] != MAGIC || u16_at(bytes, 6) != 0 {
            return Err(Error::InvalidFormat);
        }
        if u16_at(bytes, 4) != FORMAT_VERSION {
            return Err(Error::UnsupportedVersion);
        }
        let header = Header {
            schema: u64_at(bytes, 8),
            world_seed: u64_at(bytes, 16),
            checkpoint_tick: u64_at(bytes, 24),
        };
        validate_header(header, schema, limits)?;
        let sections_count = u32_at(bytes, 32) as usize;
        let inputs_count = u32_at(bytes, 36) as usize;
        if sections_count > limits.sections || inputs_count > limits.inputs {
            return Err(Error::TooLarge);
        }
        let body = &bytes[HEADER_BYTES..];
        if body.len() != u32_at(bytes, 40) as usize
            || sections_count * SECTION_HEADER_BYTES + inputs_count * INPUT_HEADER_BYTES > body.len()
        {
            return Err(Error::InvalidFormat);
        }
        if crc_segments(&bytes[..CHECKSUM_OFFSET], body) != u32_at(bytes, CHECKSUM_OFFSET) {
            return Err(Error::Checksum);
        }

        let mut rest = body;
        let mut key = None;
        for _ in 0..sections_count {
            check_section(take_section(&mut rest)?, &mut key, limits)?;
        }
        let inputs_bytes = rest;
        let sections_bytes = &body[..body.len() - rest.len()];
        let mut tick = header.checkpoint_tick;
        for _ in 0..inputs_count {
            check_input(take_input(&mut rest)?, &mut tick, header.checkpoint_tick, limits)?;
        }
        if !rest.is_empty() {
            return Err(Error::InvalidFormat);
        }
        Ok(Self { header, sections_bytes, inputs_bytes, sections_count, inputs_count })
    }

    pub fn header(&self) -> Header {
        self.header
    }

    pub fn sections(&self) -> impl ExactSizeIterator<Item = Section<'a>> + '_ {
        let mut remainder = self.sections_bytes;
        (0..self.sections_count).map(move |_| {
            take_section(&mut remainder).expect("all section records were validated at open")
        })
    }

    /// Iterating emits the exact stored order. This layer never advances
    /// simulation clocks and does not implicitly apply any input or game state.
    pub fn inputs(&self) -> impl ExactSizeIterator<Item = Input<'a>> + '_ {
        let mut remainder = self.inputs_bytes;
        (0..self.inputs_count).map(move |_| {
            take_input(&mut remainder).expect("all input records were validated at open")
        })
    }
}

fn split_record<'a>(
    stream: &mut &'a [u8], header_bytes: usize,
) -> Result<(&'a [u8], &'a [u8]), Error> {
    if stream.len() < header_bytes {
        return Err(Error::InvalidFormat);
    }
    let (head, body) = stream.split_at(header_bytes);
    let bytes_len = u32_at(head, header_bytes - 4) as usize;
    if bytes_len > body.len() {
        return Err(Error::InvalidFormat);
    }
    let (payload, next) = body.split_at(bytes_len);
    *stream = next;
    Ok((head, payload))
}

fn take_section<'a>(stream: &mut &'a [u8]) -> Result<Section<'a>, Error> {
    let (header, bytes) = split_record(stream, SECTION_HEADER_BYTES)?;
    let key = SectionKey { kind: u32_at(header, 0), shard: u32_at(header, 4) };
    Ok(Section { key, bytes })
}

fn take_input<'a>(stream: &mut &'a [u8]) -> Result<Input<'a>, Error> {
    let (header, bytes) = split_record(stream, INPUT_HEADER_BYTES)?;
    if u16_at(header, 10) != 0 {
        return Err(Error::InvalidFormat);
    }
    Ok(Input { tick: u64_at(header, 0), opcode: u16_at(header, 8), bytes })
}

// Header and fixed record reads are private and only called after length checks.
fn u16_at(data: &[u8], offset: usize) -> u16 {
    u16::from_le_bytes(data[offset..offset + 2].try_into().expect("fixed header field"))
}
fn u32_at(data: &[u8], offset: usize) -> u32 {
    u32::from_le_bytes(data[offset..offset + 4].try_into().expect("fixed header field"))
}
fn u64_at(data: &[u8], offset: usize) -> u64 {
    u64::from_le_bytes(data[offset..offset + 8].try_into().expect("fixed header field"))
}

const fn crc_table() -> [u32; 256] {
    let mut table = [0; 256];
    let mut i = 0;
    while i < table.len() {
        let mut value = i as u32;
        let mut bit = 0;
        while bit < 8 {
            value = (value >> 1) ^ ((value & 1).wrapping_neg() & 0xedb8_8320);
            bit += 1;
        }
        table[i] = value;
        i += 1;
    }
    table
}

fn crc_segments(a: &[u8], b: &[u8]) -> u32 {
    const TABLE: [u32; 256] = crc_table();
    let mut crc = !0u32;
    for &byte in a.iter().chain(b) {
        crc = TABLE[((crc as u8) ^ byte) as usize] ^ (crc >> 8);
    }
    !crc
}

#[cfg(test)]
mod tests {
    use super::*;

    const SCHEMA: u64 = 0x4e4f_4f53_5048_4552;
    const BASE: Header = Header { schema: SCHEMA, world_seed: 1122, checkpoint_tick: 20 };
    const A: SectionKey = SectionKey { kind: 1, shard: 0 };
    const B: SectionKey = SectionKey { kind: 1, shard: 7 };
    const NOOP: Input<'static> = Input { tick: 21, opcode: 1, bytes: &[] };

    fn open(bytes: &[u8]) -> Result<Checkpoint<'_>, Error> {
        Checkpoint::open(bytes, SCHEMA, Limits::default())
    }

    fn small() -> Vec<u8> {
        encode(BASE, &[Section { key: A, bytes: b"abc" }, Section { key: B, bytes: b"defg" }],
            &[Input { tick: 22, opcode: 41, bytes: b"abc" }, Input { tick: 22, opcode: 42, bytes: b"" },
              Input { tick: 50, opcode: 1, bytes: b"hi" }], Limits::default()).unwrap()
    }

    fn repair_test_crc(bytes: &mut [u8]) {
        let crc = crc_segments(&bytes[..CHECKSUM_OFFSET], &bytes[HEADER_BYTES..]);
        bytes[CHECKSUM_OFFSET..HEADER_BYTES].copy_from_slice(&crc.to_le_bytes());
    }

    #[test]
    fn canonical_round_trip_borrows_input_and_preserves_same_tick_order() {
        let bytes = small();
        assert_eq!(bytes[..8], [b'E', b'N', b'C', b'P', 1, 0, 0, 0]);
        let decoded = open(&bytes).unwrap();
        assert_eq!(decoded.header(), BASE);
        assert_eq!(decoded.sections().len(), 2);
        let first = decoded.sections().next().unwrap();
        assert_eq!(first.key, A);
        assert_eq!(first.bytes.as_ptr(), bytes[HEADER_BYTES + SECTION_HEADER_BYTES..].as_ptr());
        let sections: Vec<_> = decoded.sections().collect();
        let inputs: Vec<_> = decoded.inputs().collect();
        assert_eq!(inputs.iter().map(|input| (input.tick, input.opcode)).collect::<Vec<_>>(),
            [(22, 41), (22, 42), (50, 1)]);
        assert_eq!(encode(decoded.header(), &sections, &inputs, Limits::default()).unwrap(), bytes);
        let empty = encode(BASE, &[], &[], Limits::default()).unwrap();
        assert_eq!(empty.len(), HEADER_BYTES);
        let check = open(&empty).unwrap();
        assert_eq!(check.sections().count() + check.inputs().count(), 0);
        assert_eq!(Checkpoint::open(&bytes, 42, Limits::default()).unwrap_err(), Error::WrongSchema);
        assert_eq!(crc_segments(b"12345", b"6789"), 0xcbf4_3926);
    }

    #[test]
    fn rejects_every_truncation_trailing_bytes_and_single_bit_corruption() {
        let bytes = small();
        for cut in 0..bytes.len() {
            assert!(open(&bytes[..cut]).is_err(), "truncated to {cut}");
        }
        for i in 0..bytes.len() {
            for bit in 0..8 {
                let mut wrong = bytes.clone();
                wrong[i] ^= 1 << bit;
                assert!(open(&wrong).is_err(), "bit {bit} at byte {i}");
            }
        }
        let mut larger = bytes;
        larger.push(0);
        assert_eq!(open(&larger).unwrap_err(), Error::InvalidFormat);
    }

    #[test]
    fn rejects_semantic_framing_errors_even_with_updated_checksum() {
        let bytes = small();
        let second_key = HEADER_BYTES + SECTION_HEADER_BYTES + 3;
        let first_input = second_key + SECTION_HEADER_BYTES + 4;
        let second_input = first_input + INPUT_HEADER_BYTES + 3;
        let third_input = second_input + INPUT_HEADER_BYTES;
        for (offset, words, expected) in [
            (4, vec![2, 0], Error::UnsupportedVersion),
            (6, vec![1, 0], Error::InvalidFormat),
            (8, vec![0; 8], Error::WrongSchema),
            (32, u32::MAX.to_le_bytes().to_vec(), Error::TooLarge),
            (36, 9u32.to_le_bytes().to_vec(), Error::InvalidFormat),
            (40, 0u32.to_le_bytes().to_vec(), Error::InvalidFormat),
            (HEADER_BYTES, vec![0; 4], Error::InvalidSection),
            (HEADER_BYTES + 8, vec![0; 4], Error::InvalidSection),
            (second_key + 4, vec![0; 4], Error::SectionOrder),
            (first_input + 8, vec![0; 2], Error::InvalidInput),
            (first_input + 10, vec![1; 2], Error::InvalidFormat),
            (first_input + 12, u32::MAX.to_le_bytes().to_vec(), Error::InvalidFormat),
            (second_input, (BASE.checkpoint_tick + 1).to_le_bytes().to_vec(), Error::InputOrder),
            (third_input, u64::MAX.to_le_bytes().to_vec(), Error::ReplaySpan),
        ] {
            let mut wrong = bytes.clone();
            wrong[offset..offset + words.len()].copy_from_slice(&words);
            repair_test_crc(&mut wrong);
            assert_eq!(open(&wrong).unwrap_err(), expected, "offset {offset}");
        }
    }

    #[test]
    fn encode_and_decode_enforce_the_same_limits_with_preflight() {
        let section = Section { key: A, bytes: b"abc" };
        let input = Input { tick: 25, opcode: 2, bytes: b"ab" };
        let full = encode(BASE, &[section], &[input], Limits::default()).unwrap();
        let exact = Limits {
            bytes: full.len(), sections: 1, inputs: 1, section_bytes: 3, input_bytes: 2, replay_ticks: 5,
        };
        assert_eq!(encode(BASE, &[section], &[input], exact).unwrap(), full);
        assert!(Checkpoint::open(&full, SCHEMA, exact).is_ok());
        for (reduced, expected) in [
            (Limits { bytes: full.len() - 1, ..exact }, Error::TooLarge),
            (Limits { sections: 0, ..exact }, Error::TooLarge),
            (Limits { inputs: 0, ..exact }, Error::TooLarge),
            (Limits { section_bytes: 2, ..exact }, Error::TooLarge),
            (Limits { input_bytes: 1, ..exact }, Error::TooLarge),
            (Limits { replay_ticks: 4, ..exact }, Error::ReplaySpan),
            (Limits { replay_ticks: u64::MAX, ..exact }, Error::InvalidLimits),
            (Limits { bytes: Limits::HARD.bytes + 1, ..exact }, Error::InvalidLimits),
        ] {
            assert_eq!(encode(BASE, &[section], &[input], reduced).unwrap_err(), expected);
            assert_eq!(Checkpoint::open(&full,SCHEMA,reduced).unwrap_err(), expected);
        }
        assert_eq!(encode(BASE, &[section, section], &[], Limits::default()), Err(Error::SectionOrder));
        assert_eq!(encode(BASE, &[], &[input, NOOP], Limits::default()), Err(Error::InputOrder));
    }

    #[test]
    fn thousands_of_sections_and_inputs_round_trip_without_decode_payload_copies() {
        let section_payload = [0xabu8; 256];
        let command_payload = [63u8, 47u8, 5u8];
        let sections: Vec<_> = (0..4096).map(|shard| Section {
            key: SectionKey { kind: 1, shard },
            bytes: &section_payload,
        }).collect();
        let inputs: Vec<_> = (0..48_000).map(|i| Input {
            tick: BASE.checkpoint_tick + 1 + i / 4,
            opcode: (i % 5 + 1) as u16,
            bytes: &command_payload,
        }).collect();
        let archive = encode(BASE, &sections, &inputs, Limits::default()).unwrap();
        let parsed = open(&archive).unwrap();
        assert!(parsed.sections().eq(sections));
        assert!(parsed.inputs().eq(inputs));
    }

    #[test]
    fn stored_order_replays_a_noncommuting_integer_fixture_from_a_midrun_checkpoint() {
        fn next(mut x: u64, command: Input<'_>) -> u64 {
            x = x.rotate_left((command.tick % 64) as u32);
            for &byte in command.bytes {
                x = x.wrapping_mul(37).wrapping_add(u64::from(byte));
            }
            x ^ u64::from(command.opcode)
        }
        let original = small();
        let decoded = open(&original).unwrap();
        let action_list: Vec<_> = decoded.inputs().collect();
        let initial = decoded.header().world_seed;
        let expected = action_list.iter().copied().fold(initial, next);
        let mut scrambled = action_list.clone();
        scrambled.swap(0,1);
        assert_ne!(scrambled.into_iter().fold(initial,next), expected);
        let mid = next(next(initial, action_list[0]), action_list[1]).to_le_bytes();
        let mid_section = Section { key: A, bytes: &mid };
        let mid_header = Header { checkpoint_tick: 22, ..BASE };
        let bytes = encode(mid_header, &[mid_section], &action_list[2..], Limits::default()).unwrap();
        let restored = open(&bytes).unwrap();
        let state = u64::from_le_bytes(restored.sections().next().unwrap().bytes.try_into().unwrap());
        assert_eq!(restored.inputs().fold(state,next), expected);
    }
}
