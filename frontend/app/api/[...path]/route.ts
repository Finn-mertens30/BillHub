import { NextRequest } from 'next/server';

export const dynamic = 'force-dynamic';

const BACKEND = process.env.BILLHUB_API_URL ?? 'http://localhost:8080';

type Ctx = { params: Promise<{ path: string[] }> };

/** Node 18.14+ 的 Headers 有 getSetCookie()；这里做类型与运行时兜底。 */
function getSetCookies(headers: Headers): string[] {
  const h = headers as Headers & { getSetCookie?: () => string[] };
  if (typeof h.getSetCookie === 'function') {
    return h.getSetCookie();
  }
  const single = headers.get('set-cookie');
  return single ? [single] : [];
}

async function proxy(req: NextRequest, ctx: Ctx): Promise<Response> {
  const { path } = await ctx.params;
  const target = `${BACKEND}/api/${path.join('/')}${req.nextUrl.search}`;

  const headers = new Headers();
  // 透传登录凭据：浏览器 Cookie（登录会话）与可选的 Authorization（脚本 / curl）
  const cookie = req.headers.get('cookie');
  if (cookie) {
    headers.set('cookie', cookie);
  }
  const authorization = req.headers.get('authorization');
  if (authorization) {
    headers.set('authorization', authorization);
  }
  const contentType = req.headers.get('content-type');
  if (contentType) {
    headers.set('content-type', contentType);
  }

  const init: RequestInit = { method: req.method, headers, cache: 'no-store' };
  if (req.method !== 'GET' && req.method !== 'HEAD') {
    init.body = await req.arrayBuffer();
  }

  try {
    const res = await fetch(target, init);
    const body = await res.arrayBuffer();
    // 204/205/304 不允许带 body，必须传 null，否则 Response 构造会抛错
    const nullBody = res.status === 204 || res.status === 205 || res.status === 304;
    const outHeaders = new Headers();
    outHeaders.set('content-type', res.headers.get('content-type') ?? 'application/json; charset=utf-8');
    // 透传 Set-Cookie（登录写入 / 登出清除），浏览器据此保存或删除会话 Cookie
    for (const cookieHeader of getSetCookies(res.headers)) {
      outHeaders.append('set-cookie', cookieHeader);
    }
    return new Response(nullBody ? null : body, {
      status: res.status,
      headers: outHeaders,
    });
  } catch {
    return Response.json(
      { code: 'BACKEND_UNAVAILABLE', message: `无法连接后端（${BACKEND}），请先启动 backend（mvn spring-boot:run）` },
      { status: 502 },
    );
  }
}

export async function GET(req: NextRequest, ctx: Ctx) {
  return proxy(req, ctx);
}

export async function POST(req: NextRequest, ctx: Ctx) {
  return proxy(req, ctx);
}

export async function PATCH(req: NextRequest, ctx: Ctx) {
  return proxy(req, ctx);
}

export async function PUT(req: NextRequest, ctx: Ctx) {
  return proxy(req, ctx);
}

export async function DELETE(req: NextRequest, ctx: Ctx) {
  return proxy(req, ctx);
}
