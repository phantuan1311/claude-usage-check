// POST /api/token
//   { grant_type: "authorization_code", code, state, code_verifier }
//   { grant_type: "refresh_token", refresh_token }
// client_id và redirect_uri do server tự điền, client không đổi được.

import { CLIENT_ID, REDIRECT_URI, TOKEN_URL, UA, isStr, json, passthrough, sameOrigin } from "../../lib/anthropic.js";

export async function onRequestPost({ request }) {
  if (!sameOrigin(request)) return json({ error: "forbidden" }, 403);

  let body;
  try {
    body = await request.json();
  } catch {
    return json({ error: "bad_request" }, 400);
  }

  let payload;
  if (body?.grant_type === "authorization_code") {
    const { code, state, code_verifier } = body;
    if (!isStr(code) || !isStr(state) || !isStr(code_verifier)) return json({ error: "bad_request" }, 400);
    payload = { grant_type: "authorization_code", code, state, code_verifier, client_id: CLIENT_ID, redirect_uri: REDIRECT_URI };
  } else if (body?.grant_type === "refresh_token") {
    if (!isStr(body.refresh_token)) return json({ error: "bad_request" }, 400);
    payload = { grant_type: "refresh_token", refresh_token: body.refresh_token, client_id: CLIENT_ID };
  } else {
    return json({ error: "unsupported_grant_type" }, 400);
  }

  try {
    const res = await fetch(TOKEN_URL, {
      method: "POST",
      headers: { "Content-Type": "application/json", "User-Agent": UA },
      body: JSON.stringify(payload),
    });
    return passthrough(res);
  } catch {
    return json({ error: "upstream_unreachable" }, 502);
  }
}
