ARG NODE_BASE=node:24-alpine
FROM $NODE_BASE
WORKDIR /srv
# The release installer provides a checksum-verified copy of the ws runtime.
# Building directly from this repository uses the independent lockfile instead.
COPY LICENSE ./LICENSE
COPY licenses/v1.8.0-MIT.txt ./licenses/v1.8.0-MIT.txt
COPY relay/ ./relay/
RUN if [ -f relay/vendor/ws/index.js ]; then \
      mkdir -p node_modules && mv relay/vendor/ws node_modules/ws; \
    else \
      cp relay/package.json relay/package-lock.json ./ && \
      npm ci --omit=dev --ignore-scripts --no-audit --no-fund && npm cache clean --force; \
    fi
COPY --chown=node:node shared/relay-protocol.js ./shared/relay-protocol.js
# The installer creates sources with umask 077. Make just the code readable to
# the unprivileged process. The runtime configuration is a separate mount.
RUN chmod a+r LICENSE licenses/v1.8.0-MIT.txt && chmod a+rx licenses
RUN chmod -R a+rX relay shared node_modules
USER node
EXPOSE 8080
CMD ["node", "relay/server.js"]
