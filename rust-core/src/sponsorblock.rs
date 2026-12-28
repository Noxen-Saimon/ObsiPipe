#[derive(Debug, Clone, uniffi::Record)]
pub struct SkipSegment {
    pub start_ms: u64,
    pub end_ms: u64,
    pub category: String,
    pub uuid: String,
}

/// Filters enabled categories, sorts segments, and merges overlapping ranges
/// so playback performs a single clean seek instead of jumping twice.
#[uniffi::export]
pub fn merge_skip_segments(
    segments: Vec<SkipSegment>,
    enabled_categories: Vec<String>,
) -> Vec<SkipSegment> {
    let mut filtered: Vec<SkipSegment> = segments
        .into_iter()
        .filter(|s| {
            s.end_ms > s.start_ms + 300
                && (enabled_categories.is_empty()
                    || enabled_categories
                        .iter()
                        .any(|c| c.eq_ignore_ascii_case(&s.category)))
        })
        .collect();

    filtered.sort_by_key(|s| (s.start_ms, s.end_ms));

    let mut merged: Vec<SkipSegment> = Vec::with_capacity(filtered.len());
    for seg in filtered {
        if let Some(last) = merged.last_mut() {
            if seg.start_ms <= last.end_ms {
                if seg.end_ms > last.end_ms {
                    last.end_ms = seg.end_ms;
                }
                continue;
            }
        }
        merged.push(seg);
    }
    merged
}

/// Returns the end timestamp to skip to if position_ms falls inside a segment.
#[uniffi::export]
pub fn next_skip_target_ms(segments: Vec<SkipSegment>, position_ms: u64) -> Option<SkipSegment> {
    segments
        .into_iter()
        .find(|s| position_ms >= s.start_ms && position_ms + 250 < s.end_ms)
}

/// Extracts an 11-character YouTube video ID from common YouTube URL formats.
#[uniffi::export]
pub fn extract_youtube_video_id(input: String) -> Option<String> {
    let trimmed = input.trim();
    if is_valid_video_id(trimmed) {
        return Some(trimmed.to_string());
    }

    let after_scheme = trimmed
        .strip_prefix("https://")
        .or_else(|| trimmed.strip_prefix("http://"))
        .unwrap_or(trimmed);

    let lower = after_scheme.to_lowercase();
    if !lower.contains("youtube.com")
        && !lower.contains("youtu.be")
        && !lower.contains("youtube-nocookie.com")
    {
        return None;
    }

    if let Some(idx) = lower.find("youtu.be/") {
        let rest = &after_scheme[idx + "youtu.be/".len()..];
        let id = rest.split(&['?', '&', '#', '/'][..]).next().unwrap_or("");
        return is_valid_video_id(id).then(|| id.to_string());
    }

    if let Some(idx) = after_scheme.find("v=") {
        let rest = &after_scheme[idx + 2..];
        let id = rest.split(&['?', '&', '#', '/'][..]).next().unwrap_or("");
        return is_valid_video_id(id).then(|| id.to_string());
    }

    for marker in ["/shorts/", "/embed/", "/live/", "/v/"] {
        if let Some(idx) = lower.find(marker) {
            let rest = &after_scheme[idx + marker.len()..];
            let id = rest.split(&['?', '&', '#', '/'][..]).next().unwrap_or("");
            return is_valid_video_id(id).then(|| id.to_string());
        }
    }

    None
}

fn is_valid_video_id(candidate: &str) -> bool {
    candidate.len() == 11
        && candidate
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn merges_overlapping_segments() {
        let segs = vec![
            SkipSegment {
                start_ms: 5_000,
                end_ms: 15_000,
                category: "sponsor".into(),
                uuid: "1".into(),
            },
            SkipSegment {
                start_ms: 12_000,
                end_ms: 20_000,
                category: "intro".into(),
                uuid: "2".into(),
            },
            SkipSegment {
                start_ms: 30_000,
                end_ms: 35_000,
                category: "music_offtopic".into(),
                uuid: "3".into(),
            },
        ];

        let merged = merge_skip_segments(segs, vec!["sponsor".into(), "intro".into()]);
        assert_eq!(merged.len(), 1);
        assert_eq!(merged[0].start_ms, 5_000);
        assert_eq!(merged[0].end_ms, 20_000);
        assert_eq!(
            next_skip_target_ms(merged, 10_000).map(|s| s.end_ms),
            Some(20_000)
        );
    }

    #[test]
    fn extracts_common_youtube_urls() {
        let cases = [
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=12",
            "https://youtu.be/dQw4w9WgXcQ?si=abc",
            "https://youtube.com/shorts/dQw4w9WgXcQ",
            "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
            "dQw4w9WgXcQ",
        ];
        for c in cases {
            assert_eq!(
                extract_youtube_video_id(c.into()),
                Some("dQw4w9WgXcQ".into()),
                "failed for {c}"
            );
        }
        assert_eq!(extract_youtube_video_id("https://example.com".into()), None);
    }
}
