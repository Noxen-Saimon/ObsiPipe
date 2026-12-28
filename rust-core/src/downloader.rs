use crate::CoreError;
use parking_lot::Mutex;
use std::collections::HashMap;
use std::fs::{self, File, OpenOptions};
use std::io::{Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::Arc;
use std::thread;
use std::time::{Duration, Instant};

const MIN_PARALLEL_BYTES: u64 = 1024 * 1024; // 1 MiB
const CHUNK_BUF_SIZE: usize = 64 * 1024;
const DEFAULT_USER_AGENT: &str =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum DownloadStatus {
    Queued,
    Downloading,
    Paused,
    Completed,
    Failed,
    Cancelled,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct DownloadProgress {
    pub task_id: String,
    pub output_path: String,
    pub status: DownloadStatus,
    pub downloaded_bytes: u64,
    pub total_bytes: u64,
    pub speed_bytes_per_sec: u64,
    pub error_message: Option<String>,
}

struct TaskEntry {
    output_path: String,
    status: Mutex<DownloadStatus>,
    error_message: Mutex<Option<String>>,
    downloaded_bytes: AtomicU64,
    total_bytes: AtomicU64,
    speed_bytes_per_sec: AtomicU64,
    cancelled: AtomicBool,
}

impl TaskEntry {
    fn snapshot(&self, task_id: &str) -> DownloadProgress {
        DownloadProgress {
            task_id: task_id.to_string(),
            output_path: self.output_path.clone(),
            status: *self.status.lock(),
            downloaded_bytes: self.downloaded_bytes.load(Ordering::Relaxed),
            total_bytes: self.total_bytes.load(Ordering::Relaxed),
            speed_bytes_per_sec: self.speed_bytes_per_sec.load(Ordering::Relaxed),
            error_message: self.error_message.lock().clone(),
        }
    }
}

#[derive(uniffi::Object)]
pub struct DownloaderEngine {
    tasks: Arc<Mutex<HashMap<String, Arc<TaskEntry>>>>,
}

#[uniffi::export]
impl DownloaderEngine {
    #[uniffi::constructor]
    pub fn new() -> Self {
        Self {
            tasks: Arc::new(Mutex::new(HashMap::new())),
        }
    }

    pub fn start_download(
        &self,
        task_id: String,
        url: String,
        output_path: String,
        threads: u32,
    ) -> Result<(), CoreError> {
        if task_id.trim().is_empty() || url.trim().is_empty() || output_path.trim().is_empty() {
            return Err(CoreError::InvalidInput {
                detail: "task_id, url, and output_path must not be empty".into(),
            });
        }

        let entry = Arc::new(TaskEntry {
            output_path: output_path.clone(),
            status: Mutex::new(DownloadStatus::Queued),
            error_message: Mutex::new(None),
            downloaded_bytes: AtomicU64::new(0),
            total_bytes: AtomicU64::new(0),
            speed_bytes_per_sec: AtomicU64::new(0),
            cancelled: AtomicBool::new(false),
        });

        self.tasks.lock().insert(task_id.clone(), Arc::clone(&entry));

        let worker_count = threads.clamp(1, 8) as usize;
        thread::spawn(move || {
            *entry.status.lock() = DownloadStatus::Downloading;
            let result = run_download(&url, Path::new(&output_path), worker_count, &entry);
            entry.speed_bytes_per_sec.store(0, Ordering::Relaxed);

            match result {
                Ok(()) => {
                    *entry.status.lock() = DownloadStatus::Completed;
                }
                Err(CoreError::Cancelled) => {
                    *entry.status.lock() = DownloadStatus::Cancelled;
                    let _ = fs::remove_file(part_path(Path::new(&output_path)));
                }
                Err(err) => {
                    *entry.error_message.lock() = Some(err.to_string());
                    *entry.status.lock() = DownloadStatus::Failed;
                }
            }
        });

        Ok(())
    }

    pub fn cancel_download(&self, task_id: String) -> Result<(), CoreError> {
        let tasks = self.tasks.lock();
        let entry = tasks.get(&task_id).ok_or(CoreError::TaskNotFound { task_id })?;
        entry.cancelled.store(true, Ordering::SeqCst);
        Ok(())
    }

    pub fn get_progress(&self, task_id: String) -> Option<DownloadProgress> {
        let tasks = self.tasks.lock();
        tasks.get(&task_id).map(|e| e.snapshot(&task_id))
    }

    pub fn list_progress(&self) -> Vec<DownloadProgress> {
        let tasks = self.tasks.lock();
        tasks
            .iter()
            .map(|(id, entry)| entry.snapshot(id))
            .collect()
    }

    pub fn clear_finished(&self) {
        let mut tasks = self.tasks.lock();
        tasks.retain(|_, entry| {
            matches!(
                *entry.status.lock(),
                DownloadStatus::Queued | DownloadStatus::Downloading | DownloadStatus::Paused
            )
        });
    }
}

fn part_path(output: &Path) -> PathBuf {
    let mut name = output.file_name().unwrap_or_default().to_os_string();
    name.push(".obsipart");
    output.with_file_name(name)
}

fn build_agent() -> ureq::Agent {
    let config = ureq::Agent::config_builder()
        .timeout_global(Some(Duration::from_secs(60)))
        .build();
    config.into()
}

fn probe_range_support(agent: &ureq::Agent, url: &str) -> (u64, bool) {
    // Request a single byte range to reliably detect both length and range support.
    let resp = agent
        .get(url)
        .header("User-Agent", DEFAULT_USER_AGENT)
        .header("Range", "bytes=0-0")
        .call();

    match resp {
        Ok(r) if r.status().as_u16() == 206 => {
            let total = r
                .headers()
                .get("content-range")
                .and_then(|v| v.to_str().ok())
                .and_then(|s| s.rsplit('/').next())
                .and_then(|n| n.parse::<u64>().ok())
                .unwrap_or(0);
            (total, total > 0)
        }
        Ok(r) => {
            let len = r
                .headers()
                .get("content-length")
                .and_then(|v| v.to_str().ok())
                .and_then(|n| n.parse::<u64>().ok())
                .unwrap_or(0);
            (len, false)
        }
        Err(_) => (0, false),
    }
}

fn run_download(
    url: &str,
    output: &Path,
    workers: usize,
    entry: &Arc<TaskEntry>,
) -> Result<(), CoreError> {
    if let Some(parent) = output.parent() {
        fs::create_dir_all(parent).map_err(|e| CoreError::Io {
            detail: format!("Cannot create parent directory: {e}"),
        })?;
    }

    let temp = part_path(output);
    let agent = build_agent();
    let (total_bytes, supports_range) = probe_range_support(&agent, url);
    entry.total_bytes.store(total_bytes, Ordering::Relaxed);

    let speed_stop = Arc::new(AtomicBool::new(false));
    let speed_entry = Arc::clone(entry);
    let speed_stop_thread = Arc::clone(&speed_stop);
    let speed_handle = thread::spawn(move || {
        let mut last_bytes = 0u64;
        let mut last_time = Instant::now();
        while !speed_stop_thread.load(Ordering::Relaxed) {
            thread::sleep(Duration::from_millis(400));
            let now = Instant::now();
            let current = speed_entry.downloaded_bytes.load(Ordering::Relaxed);
            let dt = now.duration_since(last_time).as_secs_f64();
            if dt > 0.0 {
                let speed = ((current.saturating_sub(last_bytes)) as f64 / dt) as u64;
                speed_entry
                    .speed_bytes_per_sec
                    .store(speed, Ordering::Relaxed);
            }
            last_bytes = current;
            last_time = now;
        }
    });

    let dl_result = if supports_range && total_bytes >= MIN_PARALLEL_BYTES && workers > 1 {
        download_parallel(&agent, url, &temp, total_bytes, workers, entry)
    } else {
        download_single(&agent, url, &temp, entry)
    };

    speed_stop.store(true, Ordering::Relaxed);
    let _ = speed_handle.join();

    dl_result?;

    if entry.cancelled.load(Ordering::Relaxed) {
        return Err(CoreError::Cancelled);
    }

    fs::rename(&temp, output).map_err(|e| CoreError::Io {
        detail: format!("Failed to finalize file: {e}"),
    })?;

    Ok(())
}

fn download_single(
    agent: &ureq::Agent,
    url: &str,
    temp_path: &Path,
    entry: &Arc<TaskEntry>,
) -> Result<(), CoreError> {
    let mut resp = agent
        .get(url)
        .header("User-Agent", DEFAULT_USER_AGENT)
        .call()
        .map_err(|e| CoreError::Network {
            detail: format!("Request failed: {e}"),
        })?;

    if entry.total_bytes.load(Ordering::Relaxed) == 0 {
        if let Some(len) = resp
            .headers()
            .get("content-length")
            .and_then(|v| v.to_str().ok())
            .and_then(|s| s.parse::<u64>().ok())
        {
            entry.total_bytes.store(len, Ordering::Relaxed);
        }
    }

    let mut file = File::create(temp_path).map_err(|e| CoreError::Io {
        detail: format!("Cannot create temp file: {e}"),
    })?;

    let mut reader = resp.body_mut().as_reader();
    let mut buf = vec![0u8; CHUNK_BUF_SIZE];

    loop {
        if entry.cancelled.load(Ordering::Relaxed) {
            return Err(CoreError::Cancelled);
        }
        let n = reader.read(&mut buf).map_err(|e| CoreError::Network {
            detail: format!("Read error: {e}"),
        })?;
        if n == 0 {
            break;
        }
        file.write_all(&buf[..n]).map_err(|e| CoreError::Io {
            detail: format!("Write error: {e}"),
        })?;
        entry.downloaded_bytes.fetch_add(n as u64, Ordering::Relaxed);
    }

    file.flush().map_err(|e| CoreError::Io {
        detail: format!("Flush error: {e}"),
    })?;
    Ok(())
}

fn download_parallel(
    agent: &ureq::Agent,
    url: &str,
    temp_path: &Path,
    total_bytes: u64,
    workers: usize,
    entry: &Arc<TaskEntry>,
) -> Result<(), CoreError> {
    let file = File::create(temp_path).map_err(|e| CoreError::Io {
        detail: format!("Cannot create temp file: {e}"),
    })?;
    file.set_len(total_bytes).map_err(|e| CoreError::Io {
        detail: format!("Cannot preallocate file: {e}"),
    })?;
    drop(file);

    let chunk_size = total_bytes.div_ceil(workers as u64);
    let mut handles = Vec::with_capacity(workers);

    for i in 0..workers {
        let start = (i as u64) * chunk_size;
        if start >= total_bytes {
            break;
        }
        let end = ((start + chunk_size).min(total_bytes)) - 1;
        let agent = agent.clone();
        let url = url.to_string();
        let path = temp_path.to_path_buf();
        let entry = Arc::clone(entry);

        handles.push(thread::spawn(move || -> Result<(), CoreError> {
            let mut resp = agent
                .get(&url)
                .header("User-Agent", DEFAULT_USER_AGENT)
                .header("Range", &format!("bytes={start}-{end}"))
                .call()
                .map_err(|e| CoreError::Network {
                    detail: format!("Segment {i} request failed: {e}"),
                })?;

            let mut f = OpenOptions::new()
                .write(true)
                .open(&path)
                .map_err(|e| CoreError::Io {
                    detail: format!("Segment {i} open failed: {e}"),
                })?;
            f.seek(SeekFrom::Start(start)).map_err(|e| CoreError::Io {
                detail: format!("Segment {i} seek failed: {e}"),
            })?;

            let mut reader = resp.body_mut().as_reader();
            let mut buf = vec![0u8; CHUNK_BUF_SIZE];
            let expected = end - start + 1;
            let mut written = 0u64;

            while written < expected {
                if entry.cancelled.load(Ordering::Relaxed) {
                    return Err(CoreError::Cancelled);
                }
                let n = reader.read(&mut buf).map_err(|e| CoreError::Network {
                    detail: format!("Segment {i} read failed: {e}"),
                })?;
                if n == 0 {
                    break;
                }
                let to_write = (n as u64).min(expected - written) as usize;
                f.write_all(&buf[..to_write]).map_err(|e| CoreError::Io {
                    detail: format!("Segment {i} write failed: {e}"),
                })?;
                written += to_write as u64;
                entry
                    .downloaded_bytes
                    .fetch_add(to_write as u64, Ordering::Relaxed);
            }

            f.flush().map_err(|e| CoreError::Io {
                detail: format!("Segment {i} flush failed: {e}"),
            })?;
            Ok(())
        }));
    }

    let mut first_err: Option<CoreError> = None;
    for h in handles {
        match h.join() {
            Ok(Ok(())) => {}
            Ok(Err(e)) => {
                entry.cancelled.store(true, Ordering::SeqCst);
                if first_err.is_none() {
                    first_err = Some(e);
                }
            }
            Err(_) => {
                entry.cancelled.store(true, Ordering::SeqCst);
                if first_err.is_none() {
                    first_err = Some(CoreError::Io {
                        detail: "Download worker thread panicked".into(),
                    });
                }
            }
        }
    }

    if let Some(err) = first_err {
        return Err(err);
    }

    Ok(())
}
