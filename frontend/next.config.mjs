/** @type {import('next').NextConfig} */
const nextConfig = {
  reactStrictMode: true,
  poweredByHeader: false,
  // 容器镜像构建时设 NEXT_OUTPUT=standalone，产出可独立运行的 .next/standalone/server.js；
  // 本地 npm run dev / npm start 不设该变量，保持默认输出。
  output: process.env.NEXT_OUTPUT === 'standalone' ? 'standalone' : undefined,
};

export default nextConfig;
