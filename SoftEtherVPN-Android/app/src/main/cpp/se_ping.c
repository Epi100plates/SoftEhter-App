//
// ICMP reachability probe for the Android client.
//
// Uses the Linux "ping socket" (SOCK_DGRAM + IPPROTO_ICMP / IPPROTO_ICMPV6),
// which needs no root: the group range Android ships
// (net.ipv4.ping_group_range = 0 2147483647) lets any app open it, and the
// kernel maintains the ICMP identifier and the checksum. The socket is *not*
// protected with VpnService.protect(), so the packet follows the device's
// routing table: when a VPN route covers the target, the probe travels through
// the tunnel, which is exactly what host monitoring must measure.
//
// Return values (nativePingV4/nativePingV6):
//   >= 0  round-trip time in milliseconds
//   -1    timeout (no reply)
//   -2    invalid address / family mismatch
//   -3    socket() refused (no ping-socket permission on this device)
//   -4    connect()/send() failed
//   -5    receive failed
// The last failure detail is exposed through nativeLastError().
//
#define _GNU_SOURCE

#include <jni.h>

#include <arpa/inet.h>
#include <errno.h>
#include <netinet/icmp6.h>
#include <netinet/in.h>
#include <netinet/ip_icmp.h>
#include <poll.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/types.h>
#include <time.h>
#include <unistd.h>

static char g_last_error[256];

static void set_error(const char *what)
{
	snprintf(g_last_error, sizeof(g_last_error), "%s: %s", what, strerror(errno));
}

static int64_t now_ms(void)
{
	struct timespec ts;
	clock_gettime(CLOCK_MONOTONIC, &ts);
	return (int64_t)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

// One ICMP echo request/reply exchange over an already-connected socket.
static int exchange(int fd, uint8_t *packet, size_t len, int reply_type, int timeout_ms)
{
	struct pollfd pfd;
	uint8_t buf[1500];

	if (send(fd, packet, len, 0) < 0) {
		set_error("send");
		return -4;
	}

	pfd.fd = fd;
	pfd.events = POLLIN;
	pfd.revents = 0;

	const int64_t deadline = now_ms() + timeout_ms;
	for (;;) {
		const int64_t remaining = deadline - now_ms();
		if (remaining <= 0) {
			snprintf(g_last_error, sizeof(g_last_error), "timeout after %d ms", timeout_ms);
			return -1;
		}
		const int pr = poll(&pfd, 1, (int)remaining);
		if (pr < 0) {
			if (errno == EINTR)
				continue;
			set_error("poll");
			return -5;
		}
		if (pr == 0) {
			snprintf(g_last_error, sizeof(g_last_error), "timeout after %d ms", timeout_ms);
			return -1;
		}

		const ssize_t n = recv(fd, buf, sizeof(buf), 0);
		if (n < 0) {
			if (errno == EINTR || errno == EAGAIN)
				continue;
			set_error("recv");
			return -5;
		}
		if ((size_t)n < sizeof(struct icmphdr))
			continue;

		// Kernel hands ping-socket replies over without the IP header.
		const struct icmphdr *icmp = (const struct icmphdr *)buf;
		if (icmp->type != reply_type)
			continue;
		// The payload carries the token we sent; only our own reply matches.
		if ((size_t)n < len || memcmp(buf + sizeof(struct icmphdr), packet + sizeof(struct icmphdr),
					     len - sizeof(struct icmphdr)) != 0)
			continue;

		return 0;
	}
}

static void fill_token(uint8_t *dst, size_t n)
{
	for (size_t i = 0; i < n; i++)
		dst[i] = (uint8_t)(rand() & 0xff);
}

static jint ping_v4(const char *addr, jint timeout_ms)
{
	struct sockaddr_in sa;
	memset(&sa, 0, sizeof(sa));
	sa.sin_family = AF_INET;
	sa.sin_port = 0;

	if (inet_pton(AF_INET, addr, &sa.sin_addr) != 1) {
		snprintf(g_last_error, sizeof(g_last_error), "bad IPv4 address: %s", addr);
		return -2;
	}

	const int fd = socket(AF_INET, SOCK_DGRAM, IPPROTO_ICMP);
	if (fd < 0) {
		set_error("socket(AF_INET, SOCK_DGRAM, IPPROTO_ICMP)");
		return (errno == EACCES || errno == EPERM) ? -3 : -4;
	}

	if (connect(fd, (struct sockaddr *)&sa, sizeof(sa)) != 0) {
		set_error("connect");
		close(fd);
		return -4;
	}

	uint8_t packet[sizeof(struct icmphdr) + 8];
	memset(packet, 0, sizeof(packet));
	struct icmphdr *icmp = (struct icmphdr *)packet;
	icmp->type = ICMP_ECHO;
	icmp->code = 0;
	icmp->un.echo.id = 0; // the kernel rewrites it for ping sockets
	icmp->un.echo.sequence = (uint16_t)(rand() & 0xffff);
	fill_token(packet + sizeof(struct icmphdr), 8);

	const int64_t start = now_ms();
	const int rc = exchange(fd, packet, sizeof(packet), ICMP_ECHOREPLY, (int)timeout_ms);
	const int64_t elapsed = now_ms() - start;
	close(fd);

	if (rc != 0)
		return rc;
	return (jint)(elapsed < 0 ? 0 : elapsed);
}

static jint ping_v6(const char *addr, jint timeout_ms)
{
	struct sockaddr_in6 sa;
	memset(&sa, 0, sizeof(sa));
	sa.sin6_family = AF_INET6;

	if (inet_pton(AF_INET6, addr, &sa.sin6_addr) != 1) {
		snprintf(g_last_error, sizeof(g_last_error), "bad IPv6 address: %s", addr);
		return -2;
	}

	const int fd = socket(AF_INET6, SOCK_DGRAM, IPPROTO_ICMPV6);
	if (fd < 0) {
		set_error("socket(AF_INET6, SOCK_DGRAM, IPPROTO_ICMPV6)");
		return (errno == EACCES || errno == EPERM) ? -3 : -4;
	}

	if (connect(fd, (struct sockaddr *)&sa, sizeof(sa)) != 0) {
		set_error("connect");
		close(fd);
		return -4;
	}

	uint8_t packet[sizeof(struct icmp6_hdr) + 8];
	memset(packet, 0, sizeof(packet));
	struct icmp6_hdr *icmp6 = (struct icmp6_hdr *)packet;
	icmp6->icmp6_type = ICMP6_ECHO_REQUEST;
	icmp6->icmp6_code = 0;
	icmp6->icmp6_id = 0; // kernel-assigned for ping sockets
	icmp6->icmp6_seq = (uint16_t)(rand() & 0xffff);
	fill_token(packet + sizeof(struct icmp6_hdr), 8);

	const int64_t start = now_ms();
	const int rc = exchange(fd, packet, sizeof(packet), ICMP6_ECHO_REPLY, (int)timeout_ms);
	const int64_t elapsed = now_ms() - start;
	close(fd);

	if (rc != 0)
		return rc;
	return (jint)(elapsed < 0 ? 0 : elapsed);
}

JNIEXPORT jint JNICALL
Java_org_softether_android_NativePing_pingV4(JNIEnv *env, jclass clazz, jstring addr, jint timeout_ms)
{
	(void)clazz;
	if (addr == NULL)
		return -2;
	const char *a = (*env)->GetStringUTFChars(env, addr, NULL);
	if (a == NULL)
		return -2;
	const jint rc = ping_v4(a, timeout_ms);
	(*env)->ReleaseStringUTFChars(env, addr, a);
	return rc;
}

JNIEXPORT jint JNICALL
Java_org_softether_android_NativePing_pingV6(JNIEnv *env, jclass clazz, jstring addr, jint timeout_ms)
{
	(void)clazz;
	if (addr == NULL)
		return -2;
	const char *a = (*env)->GetStringUTFChars(env, addr, NULL);
	if (a == NULL)
		return -2;
	const jint rc = ping_v6(a, timeout_ms);
	(*env)->ReleaseStringUTFChars(env, addr, a);
	return rc;
}

JNIEXPORT jstring JNICALL
Java_org_softether_android_NativePing_nativeLastError(JNIEnv *env, jclass clazz)
{
	(void)clazz;
	return (*env)->NewStringUTF(env, g_last_error);
}

JNIEXPORT jboolean JNICALL
Java_org_softether_android_NativePing_nativeSupported(JNIEnv *env, jclass clazz)
{
	(void)env;
	(void)clazz;
	const int fd = socket(AF_INET, SOCK_DGRAM, IPPROTO_ICMP);
	if (fd < 0)
		return JNI_FALSE;
	close(fd);
	return JNI_TRUE;
}
