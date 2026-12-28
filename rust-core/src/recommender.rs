use std::collections::{HashMap, HashSet};

#[derive(Debug, Clone, uniffi::Record)]
pub struct FeedCandidate {
    pub video_id: String,
    pub title: String,
    pub channel_id: String,
    pub channel_name: String,
    pub duration_seconds: u64,
    pub age_hours: f64,
    pub is_live: bool,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct WatchSignal {
    pub video_id: String,
    pub title: String,
    pub channel_id: String,
    pub watch_ratio: f64,
    pub days_ago: f64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct SearchSignal {
    pub query: String,
    pub days_ago: f64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct RankedFeedItem {
    pub video_id: String,
    pub score: f64,
    pub reason: String,
}

const STOPWORDS: &[&str] = &[
    // 3+ char stopwords (EN + ID)
    "the", "and", "for", "with", "that", "this", "from", "you", "your", "are", "was", "have",
    "how", "what", "why", "when", "new", "official", "video", "audio", "full", "yang", "dan",
    "ini", "itu", "untuk", "dari", "dengan", "atau", "juga", "bisa", "pada", "nya", "ada",
    "cara", "buat", "apa", "kenapa", "saat", "sudah", "lebih", "tidak", "aja", "terbaru", "lagu",
    // 2-char stopwords so meaningful short tokens like "dj", "ai", "vr", "pc" survive
    "di", "ke", "yg", "ya", "ga", "gk", "to", "in", "on", "of", "at", "is", "it", "or", "an",
    "by", "no", "so", "up", "do", "my", "we", "he", "me", "be", "as", "vs", "ft",
];

fn tokenize(text: &str) -> Vec<String> {
    let stop: HashSet<&str> = STOPWORDS.iter().copied().collect();
    text.to_lowercase()
        .split(|c: char| !c.is_alphanumeric())
        .filter(|w| w.len() >= 2 && !stop.contains(w))
        .map(|w| w.to_string())
        .collect()
}

/// On-device feed scoring using local watch history, search history, subscriptions, and recency.
#[uniffi::export]
pub fn rank_feed_items(
    candidates: Vec<FeedCandidate>,
    history: Vec<WatchSignal>,
    search_signals: Vec<SearchSignal>,
    subscribed_channel_ids: Vec<String>,
) -> Vec<RankedFeedItem> {
    let subs: HashSet<String> = subscribed_channel_ids.into_iter().collect();
    let watched_ids: HashMap<String, f64> = history
        .iter()
        .map(|h| (h.video_id.clone(), h.watch_ratio.clamp(0.0, 1.0)))
        .collect();

    let mut channel_affinity: HashMap<String, f64> = HashMap::new();
    let mut keyword_weights: HashMap<String, f64> = HashMap::new();
    let mut search_token_weights: HashMap<String, (f64, String)> = HashMap::new();

    for signal in &history {
        let ratio = signal.watch_ratio.clamp(0.0, 1.0);
        // Recent completions carry more weight; half-life around 14 days.
        let recency = (-signal.days_ago.max(0.0) / 14.0).exp();
        let weight = (0.25 + 1.25 * ratio) * recency;

        *channel_affinity.entry(signal.channel_id.clone()).or_insert(0.0) += weight;
        for token in tokenize(&signal.title) {
            *keyword_weights.entry(token).or_insert(0.0) += weight * 0.45;
        }
    }

    for (idx, sig) in search_signals.iter().enumerate() {
        let cleaned = sig.query.trim();
        if cleaned.is_empty() {
            continue;
        }
        // Recency decay (~7 day half-life) with steep priority for the newest searches.
        let recency = (-sig.days_ago.max(0.0) / 7.0).exp();
        let rank_boost = match idx {
            0 => 1.65,
            1 => 1.3,
            2 => 1.1,
            _ => 0.85,
        };
        let weight = 5.5 * recency * rank_boost;
        let label = cleaned.to_string();

        for token in tokenize(cleaned) {
            let entry = search_token_weights
                .entry(token)
                .or_insert_with(|| (0.0, label.clone()));
            if weight > entry.0 {
                entry.1 = label.clone();
            }
            entry.0 += weight;
        }
    }

    let has_active_searches = !search_token_weights.is_empty();

    let mut scored: Vec<(FeedCandidate, f64, String)> = candidates
        .into_iter()
        .map(|item| {
            let mut score = 0.0;
            let mut reason = if item.age_hours <= 24.0 && !item.is_live {
                String::from("Baru diunggah")
            } else {
                String::from("Populer hari ini")
            };

            let is_sub = subs.contains(&item.channel_id);
            if is_sub {
                score += 4.0;
                reason = String::from("Dari langganan");
            }

            let ch_aff = channel_affinity
                .get(&item.channel_id)
                .copied()
                .unwrap_or(0.0)
                .min(8.0);
            if ch_aff > 0.0 {
                score += ch_aff * 1.1;
                if !is_sub && ch_aff >= 1.2 {
                    reason = String::from("Sering ditonton");
                }
            }

            let title_tokens = tokenize(&item.title);
            let channel_tokens = tokenize(&item.channel_name);
            let mut kw_score = 0.0;
            for tok in &title_tokens {
                if let Some(w) = keyword_weights.get(tok) {
                    kw_score += *w;
                }
            }
            if !title_tokens.is_empty() {
                let normalized_kw = (kw_score / (title_tokens.len() as f64).sqrt()).min(5.0);
                score += normalized_kw;
                if !is_sub && ch_aff < 1.2 && normalized_kw >= 0.8 {
                    reason = String::from("Topik relevan");
                }
            }

            // Search query match across title and channel name (highest relevance signal).
            let mut search_score = 0.0;
            let mut matched_label: Option<String> = None;
            let mut best_token_weight = 0.0;
            let mut seen_match_tokens: HashSet<&str> = HashSet::new();

            for tok in title_tokens.iter().chain(channel_tokens.iter()) {
                if !seen_match_tokens.insert(tok.as_str()) {
                    continue;
                }
                if let Some((w, label)) = search_token_weights.get(tok) {
                    search_score += *w;
                    if *w > best_token_weight {
                        best_token_weight = *w;
                        matched_label = Some(label.clone());
                    }
                }
            }
            if search_score > 0.0 {
                let capped = search_score.min(12.0);
                score += capped;
                if let Some(label) = matched_label {
                    reason = if item.age_hours <= 24.0 && !item.is_live {
                        format!("Baru · Pencarian: {label}")
                    } else {
                        format!("Sesuai pencarian: {label}")
                    };
                }
            } else if has_active_searches && !is_sub && ch_aff < 1.2 {
                // Keep unrelated fallback items clearly below active search topics.
                score -= 3.5;
            }

            // Fresh content gets a strong boost so brand-new uploads rise to the top
            // without burying explicit search matches under unrelated trending videos.
            let freshness = if item.is_live {
                2.8
            } else if item.age_hours <= 6.0 {
                3.2
            } else if item.age_hours <= 24.0 {
                2.5
            } else {
                2.0 * (-item.age_hours.max(0.0) / 96.0).exp()
            };
            score += freshness;

            // Strongly demote videos already mostly watched.
            if let Some(prev_ratio) = watched_ids.get(&item.video_id) {
                if *prev_ratio >= 0.8 {
                    score -= 6.0;
                    reason = String::from("Sudah ditonton");
                } else if *prev_ratio >= 0.15 {
                    score -= 1.0;
                    reason = String::from("Lanjutkan tontonan");
                }
            }

            if item.duration_seconds > 0 && item.duration_seconds < 60 && !item.is_live {
                score -= 0.4;
            }

            (item, score, reason)
        })
        .collect();

    scored.sort_by(|a, b| b.1.partial_cmp(&a.1).unwrap_or(std::cmp::Ordering::Equal));

    // Apply light per-channel diversity penalty so one creator doesn't flood the top.
    let mut seen_per_channel: HashMap<String, u32> = HashMap::new();
    let mut diversified: Vec<RankedFeedItem> = scored
        .into_iter()
        .map(|(item, base_score, reason)| {
            let count = seen_per_channel.entry(item.channel_id).or_insert(0);
            let penalty = (*count as f64) * 1.4;
            *count += 1;
            RankedFeedItem {
                video_id: item.video_id,
                score: ((base_score - penalty) * 100.0).round() / 100.0,
                reason,
            }
        })
        .collect();

    diversified.sort_by(|a, b| {
        b.score
            .partial_cmp(&a.score)
            .unwrap_or(std::cmp::Ordering::Equal)
    });
    diversified
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn prefers_subscribed_and_matching_topics_and_demotes_watched() {
        let candidates = vec![
            FeedCandidate {
                video_id: "watched".into(),
                title: "Rust Android Tutorial".into(),
                channel_id: "ch1".into(),
                channel_name: "Dev".into(),
                duration_seconds: 600,
                age_hours: 10.0,
                is_live: false,
            },
            FeedCandidate {
                video_id: "sub_new".into(),
                title: "Optimasi Baterai Kotlin Compose".into(),
                channel_id: "ch2".into(),
                channel_name: "Android ID".into(),
                duration_seconds: 900,
                age_hours: 4.0,
                is_live: false,
            },
            FeedCandidate {
                video_id: "topic_match".into(),
                title: "Rust Performance Tips".into(),
                channel_id: "ch3".into(),
                channel_name: "Systems".into(),
                duration_seconds: 800,
                age_hours: 12.0,
                is_live: false,
            },
        ];

        let history = vec![WatchSignal {
            video_id: "watched".into(),
            title: "Rust Android Tutorial".into(),
            channel_id: "ch1".into(),
            watch_ratio: 0.95,
            days_ago: 1.0,
        }];

        let ranked = rank_feed_items(candidates, history, vec![], vec!["ch2".into()]);
        assert_eq!(ranked[0].video_id, "sub_new");
        assert_eq!(ranked[0].reason, "Dari langganan");
        assert_eq!(ranked.last().unwrap().video_id, "watched");
    }

    #[test]
    fn boosts_two_letter_search_query_and_newest_uploads() {
        let candidates = vec![
            FeedCandidate {
                video_id: "generic_trending".into(),
                title: "Vlog Liburan ke Pantai".into(),
                channel_id: "ch_vlog".into(),
                channel_name: "Traveler".into(),
                duration_seconds: 600,
                age_hours: 3.0,
                is_live: false,
            },
            FeedCandidate {
                video_id: "dj_old".into(),
                title: "DJ Remix Santai 2024".into(),
                channel_id: "ch_dj1".into(),
                channel_name: "Mix Studio".into(),
                duration_seconds: 1200,
                age_hours: 200.0,
                is_live: false,
            },
            FeedCandidate {
                video_id: "dj_fresh".into(),
                title: "DJ Breakbeat Viral Terbaru".into(),
                channel_id: "ch_dj2".into(),
                channel_name: "DJ Beat ID".into(),
                duration_seconds: 240,
                age_hours: 2.0,
                is_live: false,
            },
        ];

        let searches = vec![SearchSignal {
            query: "DJ".into(),
            days_ago: 0.1,
        }];

        let ranked = rank_feed_items(candidates, vec![], searches, vec![]);
        assert_eq!(ranked[0].video_id, "dj_fresh");
        assert!(ranked[0].reason.contains("DJ"));
        assert_eq!(ranked[1].video_id, "dj_old");
        assert_eq!(ranked[2].video_id, "generic_trending");
    }
}
