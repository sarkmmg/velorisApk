import express from 'express';
import fs from 'fs';
import path from 'path';
import { fileURLToPath } from 'url';
import { buildZipBuffer, collectProjectFiles, collectProjectZipEntries } from './src/server/zipBuilder.ts';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const ANDROID_PROJECT_DIR = path.resolve(__dirname, 'android-project');
const DIST_DIR = path.resolve(__dirname, 'dist');

function parseCliFlag(flag: string): string | undefined {
  const args = process.argv.slice(2);
  for (let i = 0; i < args.length; i++) {
    const arg = args[i];
    if (arg === flag && args[i + 1]) {
      return args[i + 1];
    }
    if (arg.startsWith(`${flag}=`)) {
      return arg.slice(flag.length + 1);
    }
  }
  return undefined;
}

function resolvePort(): number {
  const cliPort = Number(parseCliFlag('--port'));
  if (Number.isInteger(cliPort) && cliPort > 0 && cliPort < 65536) {
    return cliPort;
  }
  const envPort = Number(process.env.PORT);
  const nginxPort = Number(process.env.NGINX_PORT);
  const isProd = process.env.NODE_ENV === 'production';
  if (
    Number.isInteger(envPort) &&
    envPort > 0 &&
    envPort < 65536 &&
    (isProd || !nginxPort || envPort !== nginxPort)
  ) {
    return envPort;
  }
  return Number(process.env.DEFAULT_APP_PORT) || 3000;
}

function resolveHost(): string {
  return parseCliFlag('--host') || '0.0.0.0';
}

async function startServer() {
  const app = express();

  const ZIP_CACHE_TTL_MS = 30_000;
  let cachedZip: { buffer: Buffer; builtAt: number } | null = null;
  const exportRateHits = new Map<string, { count: number; resetAt: number }>();

  function checkExportRateLimit(req: express.Request, res: express.Response): boolean {
    const ip = req.ip || req.socket.remoteAddress || 'unknown';
    const now = Date.now();
    const bucket = exportRateHits.get(ip);
    if (!bucket || now >= bucket.resetAt) {
      if (exportRateHits.size > 500) exportRateHits.clear();
      exportRateHits.set(ip, { count: 1, resetAt: now + 60_000 });
      return true;
    }
    bucket.count += 1;
    if (bucket.count > 20) {
      res.status(429).json({ error: 'Too many requests' });
      return false;
    }
    return true;
  }

  app.get('/api/health', (_req, res) => {
    res.json({ ok: true });
  });

  app.get('/api/android-files', (req, res) => {
    if (!checkExportRateLimit(req, res)) return;
    try {
      const files = collectProjectFiles(ANDROID_PROJECT_DIR);
      res.setHeader('Cache-Control', 'no-store');
      res.json({
        projectName: 'S3XY-Drive-Android',
        fileCount: files.length,
        files,
      });
    } catch (err) {
      console.error('Failed to read Android project files:', err);
      res.status(500).json({ error: 'Failed to read Android project files' });
    }
  });

  app.get('/api/android-project.zip', (req, res) => {
    if (!checkExportRateLimit(req, res)) return;
    try {
      const now = Date.now();
      let zipBuffer: Buffer;
      if (cachedZip && now - cachedZip.builtAt < ZIP_CACHE_TTL_MS) {
        zipBuffer = cachedZip.buffer;
      } else {
        const entries = collectProjectZipEntries(ANDROID_PROJECT_DIR, 'S3XY-Drive-Android');
        zipBuffer = buildZipBuffer(entries);
        cachedZip = { buffer: zipBuffer, builtAt: now };
      }
      res.setHeader('Cache-Control', 'no-store');
      res.setHeader('Content-Type', 'application/zip');
      res.setHeader('Content-Disposition', 'attachment; filename="S3XY-Drive-Android.zip"');
      res.setHeader('Content-Length', String(zipBuffer.length));
      res.send(zipBuffer);
    } catch (err) {
      console.error('Failed to build Android project ZIP:', err);
      res.status(500).json({ error: 'Failed to build Android project ZIP' });
    }
  });

  const port = resolvePort();
  const host = resolveHost();

  let viteServer: { close: () => Promise<void>; middlewares: express.RequestHandler } | null = null;
  const useStaticProd =
    process.env.NODE_ENV === 'production' && fs.existsSync(path.join(DIST_DIR, 'index.html'));

  let httpServer: ReturnType<typeof app.listen>;

  if (useStaticProd) {
    app.use(express.static(DIST_DIR));
    app.get('*', (_req, res) => {
      res.sendFile(path.join(DIST_DIR, 'index.html'));
    });
    httpServer = app.listen(port, host, () => {
      console.log(`S3XY Drive server running at http://${host}:${port}`);
    });
  } else {
    let viteReadyResolve!: () => void;
    let viteReadyReject!: (err: unknown) => void;
    const viteReady = new Promise<void>((resolve, reject) => {
      viteReadyResolve = resolve;
      viteReadyReject = reject;
    });

    app.use(async (req, res, next) => {
      try {
        await viteReady;
        if (viteServer) {
          viteServer.middlewares(req, res, next);
          return;
        }
        next();
      } catch (err) {
        next(err);
      }
    });

    httpServer = app.listen(port, host, () => {
      console.log(`S3XY Drive server running at http://${host}:${port}`);
    });

    try {
      const hmrDisabled = process.env.DISABLE_HMR === 'true';
      const { createServer: createViteServer } = await import('vite');
      viteServer = await createViteServer({
        server: {
          middlewareMode: true,
          hmr: hmrDisabled ? false : { server: httpServer },
          ws: hmrDisabled ? (false as const) : undefined,
          watch: hmrDisabled
            ? null
            : {
                ignored: ['**/android-project/**', '**/.git/**', '**/dist/**'],
              },
        },
        optimizeDeps: {
          entries: ['index.html'],
        },
        appType: 'spa',
      });
      viteReadyResolve();
    } catch (err) {
      viteReadyReject(err);
      throw err;
    }
  }

  let shuttingDown = false;
  const shutdown = async () => {
    if (shuttingDown) return;
    shuttingDown = true;
    await new Promise<void>((resolve) => {
      httpServer.close(() => resolve());
      setTimeout(resolve, 3_000).unref();
    });
    if (viteServer) {
      try {
        await viteServer.close();
      } catch (err) {
        console.error('Error closing Vite server:', err);
      }
    }
    process.exit(0);
  };

  process.on('SIGTERM', () => {
    void shutdown();
  });
  process.on('SIGINT', () => {
    void shutdown();
  });
}

startServer().catch((err) => {
  console.error('Failed to start server:', err);
  process.exit(1);
});
