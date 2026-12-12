const fs = require('fs');
const path = require('path');
const { spawnSync } = require('child_process');
const androidReleaseUrl = require('./android-release.cjs');

const projectRoot = path.resolve(__dirname, '..');
const distDir = path.join(projectRoot, 'dist');
const args = process.argv.slice(2);
const watchMode = args.includes('--watch');
const includeClassic = args.includes('--include-classic');

const staticFiles = [
  'classic.html',
  'rokuClient.js',
  'app.js'
  // Config files (app-config.json, button-types.json, rooms.json) are in public/config/
  // and are copied via copyDirectoryContents('public', distDir) below
];

function ensureDir(dirPath) {
  fs.mkdirSync(dirPath, { recursive: true });
}

function copyFile(relativePath, destinationRoot) {
  const srcPath = path.join(projectRoot, relativePath);
  const destPath = path.join(destinationRoot, relativePath);

  if (!fs.existsSync(srcPath)) {
    console.warn(`Skipping missing file: ${relativePath}`);
    return;
  }

  ensureDir(path.dirname(destPath));
  fs.copyFileSync(srcPath, destPath);
}

function copyDirectory(relativePath, destinationRoot) {
  const srcDir = path.join(projectRoot, relativePath);
  const destDir = path.join(destinationRoot, relativePath);

  if (!fs.existsSync(srcDir)) {
    return;
  }

  const entries = fs.readdirSync(srcDir, { withFileTypes: true });
  ensureDir(destDir);

  for (const entry of entries) {
    const entryRelPath = path.join(relativePath, entry.name);
    if (entry.isDirectory()) {
      copyDirectory(entryRelPath, destinationRoot);
    } else {
      copyFile(entryRelPath, destinationRoot);
    }
  }
}

function copyDirectoryContents(srcDir, destDir) {
  if (!fs.existsSync(srcDir)) {
    return;
  }

  const entries = fs.readdirSync(srcDir, { withFileTypes: true });
  ensureDir(destDir);

  for (const entry of entries) {
    const srcPath = path.join(srcDir, entry.name);
    const destPath = path.join(destDir, entry.name);

    if (entry.isDirectory()) {
      copyDirectoryContents(srcPath, destPath);
    } else {
      fs.copyFileSync(srcPath, destPath);
    }
  }
}

function cleanDist() {
  fs.rmSync(distDir, { recursive: true, force: true });
  ensureDir(distDir);
}

function buildTailwind() {
  const input = path.join(projectRoot, 'styles', 'tailwind.css');
  const output = path.join(distDir, 'tailwind.css');

  if (!fs.existsSync(input)) {
    console.warn('Skipping Tailwind build: input file not found.');
    return;
  }

  let tailwindCli;
  try {
    tailwindCli = require.resolve('tailwindcss/lib/cli.js');
  } catch (error) {
    throw new Error('Tailwind CSS CLI not found. Run "npm install" before building.');
  }

  const result = spawnSync(process.execPath, [tailwindCli, '-i', input, '-o', output, '--minify'], {
    cwd: projectRoot,
    stdio: 'inherit'
  });

  if (result.error) {
    throw result.error;
  }

  if (result.status !== 0) {
    throw new Error('Tailwind build failed');
  }
}

function build() {
  const downloadUrl = androidReleaseUrl(process.env.ROKU_ANDROID_RELEASE_REPO);

  if (!includeClassic) cleanDist();
  buildTailwind();
  staticFiles.forEach(file => copyFile(file, distDir));

  const classicPath = path.join(distDir, 'classic.html');
  let html = fs.readFileSync(classicPath, 'utf8');
  if (includeClassic) html = html.replace('data-troku-return hidden', '');
  if (downloadUrl) html = html.replace(/<!-- apk-download\s*([\s\S]*?)\s*apk-download -->/, (_, link) =>
    link.replace('__ROKU_APK_URL__', downloadUrl));
  fs.writeFileSync(classicPath, html);

  if (!includeClassic) {
    fs.renameSync(classicPath, path.join(distDir, 'index.html'));
    copyDirectoryContents(path.join(projectRoot, 'public'), distDir);
  }
  console.log(`Build complete. Assets copied to ${distDir}`);
}

const watchers = [];
const watchedDirectories = new Set();
let buildInProgress = false;
let pendingBuild = false;
let pendingReason = null;
let debounceTimer = null;

function triggerBuild(reason = 'file change') {
  if (buildInProgress) {
    pendingBuild = true;
    pendingReason = reason;
    return;
  }

  buildInProgress = true;
  const start = Date.now();
  const label = reason || 'file change';
  console.log(`Starting build (${label})...`);

  try {
    build();
    const duration = Date.now() - start;
    console.log(`Build finished (${label}) in ${duration}ms`);
  } catch (error) {
    console.error('Build failed:', error);
    if (!watchMode) process.exitCode = 1;
  } finally {
    buildInProgress = false;
    if (pendingBuild) {
      const queuedReason = pendingReason;
      pendingBuild = false;
      pendingReason = null;
      triggerBuild(queuedReason);
    }
  }
}

function scheduleRebuild(reason) {
  if (debounceTimer) {
    pendingReason = reason || pendingReason;
    return;
  }

  pendingReason = reason;
  debounceTimer = setTimeout(() => {
    debounceTimer = null;
    const reasonToUse = pendingReason || 'file change';
    pendingReason = null;
    triggerBuild(reasonToUse);
  }, 100);
}

function handleWatchEvent(eventPath) {
  const relativePath = eventPath ? path.relative(projectRoot, eventPath) : 'unknown path';
  scheduleRebuild(relativePath);
}

function watchFile(filePath) {
  if (!fs.existsSync(filePath)) {
    console.warn(`Watch skipped missing file: ${path.relative(projectRoot, filePath)}`);
    return;
  }

  const watcher = fs.watch(filePath, () => handleWatchEvent(filePath));
  watchers.push(watcher);
  console.log(`Watching file: ${path.relative(projectRoot, filePath)}`);
}

function watchDirectoryRecursive(dirPath) {
  if (watchedDirectories.has(dirPath)) {
    return;
  }

  watchedDirectories.add(dirPath);

  let watcher;
  try {
    watcher = fs.watch(dirPath, { recursive: true }, (_, filename) => {
      const watchedPath = filename ? path.join(dirPath, filename.toString()) : dirPath;
      handleWatchEvent(watchedPath);

      if (filename) {
        const candidatePath = path.join(dirPath, filename.toString());
        if (fs.existsSync(candidatePath) && fs.statSync(candidatePath).isDirectory()) {
          watchDirectoryRecursive(candidatePath);
        }
      }
    });
    console.log(`Watching directory (recursive): ${path.relative(projectRoot, dirPath)}`);
  } catch (error) {
    if (error.code !== 'ERR_FEATURE_UNAVAILABLE_ON_PLATFORM') {
      throw error;
    }

    watcher = fs.watch(dirPath, (_, filename) => {
      const watchedPath = filename ? path.join(dirPath, filename.toString()) : dirPath;
      handleWatchEvent(watchedPath);

      if (filename) {
        const candidatePath = path.join(dirPath, filename.toString());
        if (fs.existsSync(candidatePath) && fs.statSync(candidatePath).isDirectory()) {
          watchDirectoryRecursive(candidatePath);
        }
      }
    });
    console.log(`Watching directory: ${path.relative(projectRoot, dirPath)}`);

    const entries = fs.readdirSync(dirPath, { withFileTypes: true });
    entries
      .filter(entry => entry.isDirectory())
      .forEach(entry => watchDirectoryRecursive(path.join(dirPath, entry.name)));
  }

  watchers.push(watcher);
}

function setupWatchers() {
  staticFiles.forEach(file => watchFile(path.join(projectRoot, file)));

  const directoryWatchTargets = [
    path.join(projectRoot, 'styles'),
    path.join(projectRoot, 'public')
  ];

  directoryWatchTargets.forEach(dirPath => {
    if (fs.existsSync(dirPath)) {
      watchDirectoryRecursive(dirPath);
    }
  });

  console.log('Watching for changes. Press Ctrl+C to stop.');
}

process.on('SIGINT', () => {
  console.log('\nStopping watcher...');
  watchers.forEach(watcher => watcher.close());
  process.exit(0);
});

triggerBuild('initial build');

if (watchMode) {
  setupWatchers();
}
