# syntax=docker/dockerfile:1

# ---------- 构建阶段：npm ci + next build（NEXT_OUTPUT=standalone 产出可独立运行的 server.js） ----------
FROM node:22-alpine AS build
WORKDIR /app
ARG NPM_REGISTRY=https://registry.npmjs.org
ENV NEXT_TELEMETRY_DISABLED=1 \
    NEXT_OUTPUT=standalone
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm config set registry "$NPM_REGISTRY" \
    && npm ci --no-audit --no-fund
COPY . .
RUN npm run build

# ---------- 运行阶段：只带 standalone 产物 + 静态资源，不带源码与 devDependencies ----------
FROM node:22-alpine AS runner
WORKDIR /app
ENV NODE_ENV=production \
    NEXT_TELEMETRY_DISABLED=1 \
    PORT=3000 \
    HOSTNAME=0.0.0.0
COPY --from=build /app/.next/standalone ./
COPY --from=build /app/.next/static ./.next/static
COPY --from=build /app/public ./public
EXPOSE 3000
CMD ["node", "server.js"]
