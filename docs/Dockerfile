FROM oven/bun:1.5-alpine AS build
WORKDIR /docs
COPY package.json bun.lock ./
RUN bun install --frozen-lockfile
COPY . .
RUN bun run build

FROM nginx:alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /docs/out /usr/share/nginx/html
