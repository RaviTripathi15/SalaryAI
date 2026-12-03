# syntax=docker/dockerfile:1.7

FROM node:24-alpine AS build

WORKDIR /app

COPY package.json package-lock.json ./
RUN npm ci

COPY . .

# The public API base is a build-time setting. Empty keeps same-origin
# /api/v1 requests, which is the recommended production default.
ARG VITE_API_BASE_URL=""
ENV VITE_API_BASE_URL=${VITE_API_BASE_URL}

RUN npm run build

FROM nginx:1.27-alpine AS runtime

COPY nginx/default.conf.template /etc/nginx/templates/default.conf.template
COPY nginx/security-headers.conf /etc/nginx/snippets/security-headers.conf
COPY nginx/nginx.conf /etc/nginx/nginx.conf
COPY nginx/docker-entrypoint.sh /usr/local/bin/salaryai-entrypoint
COPY --from=build /app/dist /usr/share/nginx/html

RUN chmod 0755 /usr/local/bin/salaryai-entrypoint \
    && rm -f /etc/nginx/conf.d/default.conf

# Same-origin API proxying is optional but enabled by default in the local
# Compose stack. A managed ingress can replace this with its own routing.
ENV BACKEND_ORIGIN=http://127.0.0.1:8080

# The official nginx image creates the `nginx` user. The custom nginx.conf
# keeps the PID and all temporary paths in /tmp, so the master process can run
# without root privileges.
USER nginx

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
    CMD ["wget", "-q", "-O", "/dev/null", "http://127.0.0.1:8080/healthz"]

STOPSIGNAL SIGQUIT

ENTRYPOINT ["/usr/local/bin/salaryai-entrypoint"]
