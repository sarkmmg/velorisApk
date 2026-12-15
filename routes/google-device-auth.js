/* Google OAuth 2.0 Device Flow (google.com/device) — Tesla Browser / TV ავტორიზაციისთვის */

const DEVICE_CODE_URL = 'https://oauth2.googleapis.com/device/code';
const TOKEN_URL = 'https://oauth2.googleapis.com/token';
const DEVICE_SCOPE = [
  'openid',
  'email',
  'profile',
  'https://www.googleapis.com/auth/youtube.readonly'
].join(' ');

function getDeviceCreds() {
  const clientId = String(process.env.GOOGLE_DEVICE_CLIENT_ID || '').trim();
  const clientSecret = String(process.env.GOOGLE_DEVICE_CLIENT_SECRET || '').trim();
  return { clientId, clientSecret };
}

module.exports = function registerGoogleDeviceAuth(app) {
  // 1. კოდის მოთხოვნა Google-იდან (google.com/device)
  app.post('/api/google/device/start', async (req, res) => {
    const { clientId } = getDeviceCreds();
    if (!clientId) {
      return res.status(503).json({
        ok: false,
        error: 'not_configured',
        message: 'GOOGLE_DEVICE_CLIENT_ID არ არის გაწერილი Render-ში'
      });
    }

    try {
      const body = new URLSearchParams({
        client_id: clientId,
        scope: DEVICE_SCOPE
      });
      const r = await fetch(DEVICE_CODE_URL, {
        method: 'POST',
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
        body: body.toString()
      });
      const data = await r.json().catch(() => ({}));
      if (!r.ok || !data.device_code || !data.user_code) {
        return res.status(r.status || 400).json({
          ok: false,
          error: data.error || 'device_code_failed',
          message: data.error_description || 'კოდის მიღება ვერ მოხერხდა'
        });
      }

      return res.json({
        ok: true,
        device_code: data.device_code,
        user_code: data.user_code,
        verification_url: data.verification_url || 'https://www.google.com/device',
        expires_in: Number(data.expires_in) || 1800,
        interval: Math.max(5, Number(data.interval) || 5)
      });
    } catch (e) {
      return res.status(502).json({
        ok: false,
        error: 'network_error',
        message: 'Google-თან კავშირი ვერ დამყარდა'
      });
    }
  });

  // 2. შემოწმება: დაადასტურა თუ არა მომხმარებელმა ტელეფონზე
  app.post('/api/google/device/poll', async (req, res) => {
    const { clientId, clientSecret } = getDeviceCreds();
    const deviceCode = String((req.body && req.body.device_code) || '').trim();

    if (!clientId || !clientSecret) {
      return res.status(503).json({
        ok: false,
        pending: false,
        error: 'not_configured',
        message: 'GOOGLE_DEVICE_CLIENT_ID ან GOOGLE_DEVICE_CLIENT_SECRET აკლია Render-ში'
      });
    }
    if (!deviceCode) {
      return res.status(400).json({ ok: false, pending: false, error: 'missing_device_code' });
    }

    try {
      const body = new URLSearchParams({
        client_id: clientId,
        client_secret: clientSecret,
        device_code: deviceCode,
        grant_type: 'urn:ietf:params:oauth:grant-type:device_code'
      });
      const r = await fetch(TOKEN_URL, {
        method: 'POST',
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
        body: body.toString()
      });
      const data = await r.json().catch(() => ({}));

      if (r.ok && data.access_token) {
        return res.json({
          ok: true,
          access_token: data.access_token,
          refresh_token: data.refresh_token || '',
          expires_in: Number(data.expires_in) || 3600
        });
      }

      const err = data.error || 'unknown_error';
      if (err === 'authorization_pending' || err === 'slow_down') {
        return res.json({ ok: false, pending: true, error: err });
      }

      return res.json({
        ok: false,
        pending: false,
        error: err,
        message: data.error_description || 'ავტორიზაცია გაუქმდა ან ვადა გაუვიდა'
      });
    } catch (e) {
      return res.status(502).json({ ok: false, pending: true, error: 'network_error' });
    }
  });

  // 3. ტოკენის ავტომატური განახლება (რომ Tesla-ს ბრაუზერი აღარ გამოვიდეს სესიიდან)
  app.post('/api/google/device/refresh', async (req, res) => {
    const { clientId, clientSecret } = getDeviceCreds();
    const refreshToken = String((req.body && req.body.refresh_token) || '').trim();

    if (!clientId || !clientSecret || !refreshToken) {
      return res.status(400).json({ ok: false, error: 'missing_params' });
    }

    try {
      const body = new URLSearchParams({
        client_id: clientId,
        client_secret: clientSecret,
        refresh_token: refreshToken,
        grant_type: 'refresh_token'
      });
      const r = await fetch(TOKEN_URL, {
        method: 'POST',
        headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
        body: body.toString()
      });
      const data = await r.json().catch(() => ({}));
      if (!r.ok || !data.access_token) {
        return res.status(401).json({ ok: false, error: data.error || 'refresh_failed' });
      }
      return res.json({
        ok: true,
        access_token: data.access_token,
        expires_in: Number(data.expires_in) || 3600
      });
    } catch (e) {
      return res.status(502).json({ ok: false, error: 'network_error' });
    }
  });
};