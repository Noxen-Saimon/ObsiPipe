pub mod cache;
pub mod downloader;
pub mod recommender;
pub mod sponsorblock;

uniffi::setup_scaffolding!();

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum CoreError {
    #[error("Network error: {detail}")]
    Network { detail: String },
    #[error("IO error: {detail}")]
    Io { detail: String },
    #[error("Invalid input: {detail}")]
    InvalidInput { detail: String },
    #[error("Task not found: {task_id}")]
    TaskNotFound { task_id: String },
    #[error("Task cancelled")]
    Cancelled,
}

#[uniffi::export]
pub fn core_version() -> String {
    env!("CARGO_PKG_VERSION").to_string()
}
