module.exports = function androidReleaseUrl(value) {
  const repo = value?.trim();
  if (!repo) return '';
  if (!/^[A-Za-z0-9-]+\/[A-Za-z0-9][A-Za-z0-9._-]*$/.test(repo)) {
    throw new Error('ANDROID_RELEASE_REPO must be in owner/repo format.');
  }
  return `https://github.com/${repo}/releases/latest/download/toddler-tv-remote.apk`;
};
