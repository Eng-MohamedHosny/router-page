/**
 * One small JSON document on disk (userData). Writes are atomic (temp file + rename) so a crash or a
 * power cut on an old PC cannot leave a half-written file; an unreadable file is kept aside as
 * `<name>.bad` and the app starts from defaults.
 */
import fs from 'node:fs';
import path from 'node:path';

export class JsonFile<T> {
  constructor(
    readonly file: string,
    private readonly log: (m: string) => void = () => {},
  ) {}

  read(): T | undefined {
    let text: string;
    try {
      text = fs.readFileSync(this.file, 'utf8');
    } catch {
      return undefined; // first run
    }
    try {
      return JSON.parse(text) as T;
    } catch (e) {
      this.log(`unreadable ${path.basename(this.file)}: ${(e as Error).message}`);
      try {
        fs.renameSync(this.file, `${this.file}.bad`);
      } catch {
        /* keep going with defaults */
      }
      return undefined;
    }
  }

  /** Throws when the disk write fails, so callers can report it instead of pretending it was saved. */
  write(value: T): void {
    fs.mkdirSync(path.dirname(this.file), { recursive: true });
    const tmp = `${this.file}.${process.pid}.tmp`;
    fs.writeFileSync(tmp, JSON.stringify(value, null, 2) + '\n', { mode: 0o600 });
    fs.renameSync(tmp, this.file);
  }
}
