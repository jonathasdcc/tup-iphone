"""Writes a made-up NOOP backup, to try the import in the simulator. Every value is invented."""
import datetime, json, os, sqlite3, sys, tempfile, zipfile

out = sys.argv[1]
db = os.path.join(tempfile.mkdtemp(), "noop-backup.sqlite")
c = sqlite3.connect(db)
c.executescript("""
CREATE TABLE grdb_migrations (identifier TEXT NOT NULL PRIMARY KEY);
INSERT INTO grdb_migrations VALUES ('v95-food-classification');
CREATE TABLE device (id TEXT PRIMARY KEY, mac TEXT, name TEXT, firstSeen INTEGER, lastSeen INTEGER);
INSERT INTO device VALUES ('my-whoop', NULL, 'WHOOP', 0, 0);
CREATE TABLE dailyMetric (deviceId TEXT NOT NULL, day TEXT NOT NULL, totalSleepMin DOUBLE, efficiency DOUBLE, restingHr INTEGER, avgHrv DOUBLE,
  recovery DOUBLE, strain DOUBLE, energyCoverageSeconds INTEGER, PRIMARY KEY (deviceId, day));
CREATE TABLE sleepSession (deviceId TEXT NOT NULL, startTs INTEGER NOT NULL, endTs INTEGER NOT NULL, efficiency DOUBLE, restingHr INTEGER, avgHrv DOUBLE,
  stagesJSON TEXT, userEdited BOOLEAN NOT NULL DEFAULT 0, PRIMARY KEY (deviceId, startTs));
CREATE TABLE workout (deviceId TEXT NOT NULL, startTs INTEGER NOT NULL, endTs INTEGER NOT NULL, sport TEXT NOT NULL, source TEXT NOT NULL,
  durationS DOUBLE, avgHr INTEGER, PRIMARY KEY (deviceId, startTs, sport));
""")
today = datetime.date.today()
for i in range(20):
    day = today - datetime.timedelta(days=200 - i)
    wake = int(datetime.datetime.combine(day, datetime.time(7)).timestamp())
    c.execute("INSERT INTO dailyMetric VALUES ('my-whoop-noop', ?, ?, 90, 55, 60, 65, 50, 1)", (day.isoformat(), 420 + i))
    c.execute("INSERT INTO sleepSession VALUES ('my-whoop-noop', ?, ?, 0.9, 55, 60, NULL, 0)", (wake - 8 * 3600, wake))
    if i % 4 == 0:
        c.execute("INSERT INTO workout VALUES ('my-whoop', ?, ?, 'Running', 'manual', 1800, 140)", (wake + 36000, wake + 37800))
c.commit()
c.close()
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
    z.write(db, "noop-backup.sqlite")
    z.writestr("settings.json", json.dumps({}))
