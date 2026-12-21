# The image of the proxy. The worker builds it one time for each version of the worker.
FROM alpine:3.22
RUN apk add --no-cache tinyproxy
COPY --chown=tinyproxy:tinyproxy tinyproxy.conf start-proxy.sh /etc/rossumworks/
USER tinyproxy
ENTRYPOINT ["sh", "/etc/rossumworks/start-proxy.sh"]
