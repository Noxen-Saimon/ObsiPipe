use parking_lot::Mutex;
use std::collections::{HashMap, VecDeque};
use std::time::{Duration, Instant};

struct CacheEntry {
    value: String,
    byte_len: usize,
    expires_at: Instant,
}

struct CacheState {
    entries: HashMap<String, CacheEntry>,
    order: VecDeque<String>,
    total_bytes: usize,
    max_bytes: usize,
    max_entries: usize,
    hits: u64,
    misses: u64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct CacheStats {
    pub entry_count: u64,
    pub total_bytes: u64,
    pub max_bytes: u64,
    pub hits: u64,
    pub misses: u64,
}

#[derive(uniffi::Object)]
pub struct MetadataCache {
    state: Mutex<CacheState>,
}

#[uniffi::export]
impl MetadataCache {
    #[uniffi::constructor]
    pub fn new(max_bytes: u64, max_entries: u64) -> Self {
        Self {
            state: Mutex::new(CacheState {
                entries: HashMap::new(),
                order: VecDeque::new(),
                total_bytes: 0,
                max_bytes: max_bytes.max(64 * 1024) as usize,
                max_entries: max_entries.max(32) as usize,
                hits: 0,
                misses: 0,
            }),
        }
    }

    pub fn put(&self, key: String, value: String, ttl_seconds: u64) {
        let mut st = self.state.lock();
        let byte_len = key.len() + value.len();

        // Skip entries larger than the entire cache budget.
        if byte_len > st.max_bytes {
            return;
        }

        if let Some(prev) = st.entries.remove(&key) {
            st.total_bytes = st.total_bytes.saturating_sub(prev.byte_len);
            st.order.retain(|k| k != &key);
        }

        let now = Instant::now();
        Self::evict_expired(&mut st, now);

        while st.total_bytes + byte_len > st.max_bytes || st.entries.len() >= st.max_entries {
            if let Some(oldest) = st.order.pop_front() {
                if let Some(removed) = st.entries.remove(&oldest) {
                    st.total_bytes = st.total_bytes.saturating_sub(removed.byte_len);
                }
            } else {
                break;
            }
        }

        let expires_at = now + Duration::from_secs(ttl_seconds.max(1));
        st.total_bytes += byte_len;
        st.order.push_back(key.clone());
        st.entries.insert(
            key,
            CacheEntry {
                value,
                byte_len,
                expires_at,
            },
        );
    }

    pub fn get(&self, key: String) -> Option<String> {
        let mut st = self.state.lock();
        let now = Instant::now();

        let expired = st
            .entries
            .get(&key)
            .map(|e| now >= e.expires_at)
            .unwrap_or(false);

        if expired {
            if let Some(removed) = st.entries.remove(&key) {
                st.total_bytes = st.total_bytes.saturating_sub(removed.byte_len);
                st.order.retain(|k| k != &key);
            }
            st.misses += 1;
            return None;
        }

        if let Some(val) = st.entries.get(&key).map(|e| e.value.clone()) {
            st.order.retain(|k| k != &key);
            st.order.push_back(key);
            st.hits += 1;
            Some(val)
        } else {
            st.misses += 1;
            None
        }
    }

    pub fn remove(&self, key: String) {
        let mut st = self.state.lock();
        if let Some(removed) = st.entries.remove(&key) {
            st.total_bytes = st.total_bytes.saturating_sub(removed.byte_len);
            st.order.retain(|k| k != &key);
        }
    }

    pub fn clear(&self) {
        let mut st = self.state.lock();
        st.entries.clear();
        st.order.clear();
        st.total_bytes = 0;
    }

    pub fn stats(&self) -> CacheStats {
        let mut st = self.state.lock();
        Self::evict_expired(&mut st, Instant::now());
        CacheStats {
            entry_count: st.entries.len() as u64,
            total_bytes: st.total_bytes as u64,
            max_bytes: st.max_bytes as u64,
            hits: st.hits,
            misses: st.misses,
        }
    }
}

impl MetadataCache {
    fn evict_expired(st: &mut CacheState, now: Instant) {
        let expired_keys: Vec<String> = st
            .entries
            .iter()
            .filter(|(_, e)| now >= e.expires_at)
            .map(|(k, _)| k.clone())
            .collect();

        for key in expired_keys {
            if let Some(removed) = st.entries.remove(&key) {
                st.total_bytes = st.total_bytes.saturating_sub(removed.byte_len);
                st.order.retain(|k| k != &key);
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cache_evicts_lru_and_tracks_stats() {
        let cache = MetadataCache::new(64 * 1024, 32);
        cache.put("a".into(), "1".into(), 60);
        cache.put("b".into(), "2".into(), 60);
        assert_eq!(cache.get("a".into()), Some("1".into()));
        assert_eq!(cache.get("missing".into()), None);
        let stats = cache.stats();
        assert_eq!(stats.hits, 1);
        assert_eq!(stats.misses, 1);
        assert_eq!(stats.entry_count, 2);
        cache.clear();
        assert_eq!(cache.stats().entry_count, 0);
    }

    #[test]
    fn cache_expires_entries() {
        let cache = MetadataCache::new(64 * 1024, 32);
        cache.put("short".into(), "val".into(), 1);
        std::thread::sleep(Duration::from_millis(1100));
        assert_eq!(cache.get("short".into()), None);
    }
}
