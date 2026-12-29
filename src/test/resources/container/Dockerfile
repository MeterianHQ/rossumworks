# The image of the integration tests with a real Docker. The build context is src/test/resources.
FROM alpine:3.22 AS root-user
RUN apk add --no-cache bash git jq tmux

FROM root-user AS normal-user
COPY --chmod=755 fake-claude.sh /usr/local/bin/claude
COPY --chmod=755 fake-claude-live.sh /usr/local/bin/claude-live
COPY stream/ /opt/stream/
RUN adduser -D factory && mkdir /claude && chown factory:factory /claude
USER factory
# The entry point of an image must not replace the main process of the container.
ENTRYPOINT ["false"]

# A claude with a login: the usage session gives the stream of a successful session.
FROM normal-user AS logged-in-claude
USER root
RUN mv /usr/local/bin/claude /usr/local/bin/fake-claude
COPY --chmod=755 fake-claude-logged-in.sh /usr/local/bin/claude
USER factory

FROM normal-user AS user-path
ENV PATH=/home/factory/bin:$PATH

FROM normal-user AS root-workspace
USER root
WORKDIR /workspace
USER factory

FROM root-workspace AS user-workspace
USER root
RUN chown factory:factory /workspace
USER factory

FROM root-workspace AS other-user-workspace
USER root
RUN adduser -D other && chown other:other /workspace
USER factory
