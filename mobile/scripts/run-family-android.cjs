const { spawnSync } = require('node:child_process');
const path = require('node:path');
const dir = path.resolve(__dirname, '../../android-family');
const windows = process.platform === 'win32';
const build = windows ? spawnSync('cmd.exe', ['/d', '/c', 'gradlew.bat installDebug'], { cwd: dir, stdio: 'inherit' })
                      : spawnSync('./gradlew', ['installDebug'], { cwd: dir, stdio: 'inherit' });
if (build.status !== 0) process.exit(build.status || 1);
const adb = process.env.ANDROID_HOME ? path.join(process.env.ANDROID_HOME, 'platform-tools', windows ? 'adb.exe' : 'adb') : 'adb';
const launch = spawnSync(adb, ['shell', 'am', 'start', '-n', 'com.safesteps.app/.MainActivity'], { stdio: 'inherit' });
process.exit(launch.status ?? 1);
