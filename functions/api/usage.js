// GET /api/usage  (Authorization: Bearer <access_token>)

import { OAUTH_BETA, UA, USAGE_URL, json, passthrough, sameOrigin } from "../../lib/anthropic.js";

export async function onRequestGet({ request }) {
  if (!sameOrigin(request)) return json({ error: "forbidden" }, 403);

  const auth = request.headers.get("Authorization") || "";
  if (!/^Bearer \S{10,4096}$/.test(auth)) return json({ error: "unauthorized" }, 401);

  try {
    const res = await fetch(USAGE_URL, {
      headers: { Authorization: auth, "anthropic-beta": OAUTH_BETA, "User-Agent": UA },
    });
    return passthrough(res);
  } catch {
    return json({ error: "upstream_unreachable" }, 502);
  }
}
