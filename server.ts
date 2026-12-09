import express from 'express';
import path from 'path';
import { fileURLToPath } from 'url';
import { buildZipBuffer, collectProjectFiles, collectProjectZipEntries } from './src/server/zipBuilder.ts';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const ANDROID_PROJECT_DIR = path.resolve(__dirname, 'android-project');
const DIST_DIR = path.resolve(__dirname, 'dist');

async function startServer() {
  const app = express();
  app.use(express.json());

  app.get('/api/android-files', (_req, res) => {
    try {
      const files = collectProjectFiles(ANDROID_PROJECT_DIR);
      res.setHeader('Cache-Control', 'no-store');
      res.json({
        projectName: 'TeslaMedia',
        fileCount: files.length,
        files,
      });
    } catch {
      res.status(500).json({ error: 'Failed to read Android project files' });
    }
  });

  app.get('/api/android-project.zip', (_req, res) => {
    try {
      const entries = collectProjectZipEntries(ANDROID_PROJECT_DIR, 'TeslaMedia');
      const zipBuffer = buildZipBuffer(entries);
      res.setHeader('Cache-Control', 'no-store');
      res.setHeader('Content-Type', 'application/zip');
      res.setHeader('Content-Disposition', 'attachment; filename="TeslaMedia-Android.zip"');
      res.setHeader('Content-Length', String(zipBuffer.length));
      res.send(zipBuffer);
    } catch {
      res.status(500).json({ error: 'Failed to build Android project ZIP' });
    }
  });

  if (process.env.NODE_ENV === 'production') {
    app.use(express.static(DIST_DIR));
    app.get('*', (_req, res) => {
      res.sendFile(path.join(DIST_DIR, 'index.html'));
    });
  } else {
    let viteMiddleware: express.RequestHandler | null = null;
    const viteInitPromise = import('vite')
      .then(({ createServer: createViteServer }) =>
        createViteServer({
          server: { middlewareMode: true, allowedHosts: true },
          appType: 'spa',
        })
      )
      .then((vite) => {
        viteMiddleware = vite.middlewares;
      });

    app.use(async (req, res, next) => {
      try {
        if (!viteMiddleware) {
          await viteInitPromise;
        }
        if (viteMiddleware) {
          return viteMiddleware(req, res, next);
        }
        return next();
      } catch (err) {
        return next(err);
      }
    });
  }

  const port = Number(process.env.PORT) || 3000;
  app.listen(port, '0.0.0.0', () => {
    console.log(`TeslaKey Companion server running at http://localhost:${port}`);
  });
}

startServer();
