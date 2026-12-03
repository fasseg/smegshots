import { vi } from 'vitest';

/** Minimal XMLHttpRequest stand-in: tests drive progress and the final response by hand. */
export class FakeXhr {
  static instances: FakeXhr[] = [];

  status = 0;
  statusText = '';
  responseText = '';
  method = '';
  url = '';
  body: FormData | null = null;
  aborted = false;
  readonly headers: Record<string, string> = {};
  readonly upload = { listeners: new Map<string, (event: ProgressEvent) => void>(), addEventListener: vi.fn() };
  private readonly listeners = new Map<string, () => void>();

  constructor() {
    this.upload.addEventListener.mockImplementation((type: string, handler: (event: ProgressEvent) => void) => {
      this.upload.listeners.set(type, handler);
    });
    FakeXhr.instances.push(this);
  }

  addEventListener(type: string, handler: () => void): void {
    this.listeners.set(type, handler);
  }

  open(method: string, url: string): void {
    this.method = method;
    this.url = url;
  }

  setRequestHeader(name: string, value: string): void {
    this.headers[name] = value;
  }

  send(body: FormData): void {
    this.body = body;
  }

  abort(): void {
    this.aborted = true;
    this.listeners.get('abort')?.();
  }

  progress(loaded: number, total: number): void {
    this.upload.listeners.get('progress')?.({ lengthComputable: true, loaded, total } as ProgressEvent);
  }

  respond(status: number, body: unknown, statusText = ''): void {
    this.status = status;
    this.statusText = statusText;
    this.responseText = body === undefined ? '' : JSON.stringify(body);
    this.listeners.get('load')?.();
  }

  fail(): void {
    this.listeners.get('error')?.();
  }

  /** Installs the fake on the global and resets the instance list. */
  static install(): void {
    FakeXhr.instances = [];
    vi.stubGlobal('XMLHttpRequest', FakeXhr);
  }

  /** Name of the uploaded file part, once sent. */
  get fileName(): string | null {
    const part = this.body?.get('file');
    return part instanceof File ? part.name : null;
  }

  /** Waits for the request carrying the named file; hashing finishes in no fixed order, so index lookups are unreliable. */
  static async sent(fileName: string): Promise<FakeXhr> {
    return vi.waitFor(() => {
      const xhr = FakeXhr.instances.find((i) => i.fileName === fileName);
      if (xhr === undefined) throw new Error(`upload of ${fileName} not sent yet`);
      return xhr;
    });
  }
}
