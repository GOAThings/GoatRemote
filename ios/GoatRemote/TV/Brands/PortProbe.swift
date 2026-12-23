import Foundation

/// Asks many addresses at once which of their ports accept a connection, with plain sockets on one thread. An
/// NWConnection for each was too much: hundreds of them take longer to start than a TV takes to answer, and run out of
/// the 256 files that iOS lets an app have open, so the search missed TVs that were there.
enum PortProbe {
    struct Target: Equatable, Sendable {
        let host: String
        let port: Int
    }

    /// Sockets open at the same time: well under those 256, which the rest of the app needs too.
    static let limit = 160

    /// The ones that accept a connection within [timeout] seconds, for up to [limit] at a time.
    static func answering(_ targets: [Target], timeout: TimeInterval) async -> [Target] {
        await withCheckedContinuation { cont in
            DispatchQueue.global(qos: .userInitiated).async { cont.resume(returning: ask(targets, timeout)) }
        }
    }

    /// Starts every connection, then waits for all of them together.
    private static func ask(_ targets: [Target], _ timeout: TimeInterval) -> [Target] {
        var open: [Target] = []
        var sockets: [pollfd] = []
        var asked: [Target] = []
        defer { sockets.forEach { close($0.fd) } }
        for target in targets.prefix(limit) {
            var address = sockaddr_in()
            address.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
            address.sin_family = sa_family_t(AF_INET)
            address.sin_port = in_port_t(truncatingIfNeeded: target.port).bigEndian
            guard inet_pton(AF_INET, target.host, &address.sin_addr) == 1 else { continue }
            let fd = socket(AF_INET, SOCK_STREAM, 0)
            guard fd >= 0 else { continue }
            _ = fcntl(fd, F_SETFL, fcntl(fd, F_GETFL) | O_NONBLOCK)
            let started = withUnsafePointer(to: &address) {
                $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { connect(fd, $0, socklen_t(MemoryLayout<sockaddr_in>.size)) }
            }
            guard started == 0 || errno == EINPROGRESS else {
                close(fd)
                continue
            }
            sockets.append(pollfd(fd: fd, events: Int16(POLLOUT), revents: 0))
            asked.append(target)
        }
        let end = DispatchTime.now() + timeout
        while !sockets.isEmpty {
            let now = DispatchTime.now()
            guard now < end else { break }
            let left = Int32((end.uptimeNanoseconds - now.uptimeNanoseconds) / 1_000_000) + 1
            guard poll(&sockets, nfds_t(sockets.count), left) > 0 else { break }
            for i in sockets.indices.reversed() where sockets[i].revents != 0 {
                // Writable without an error: connected. A closed port, or nobody there, is an error.
                var error: Int32 = 0
                var size = socklen_t(MemoryLayout<Int32>.size)
                if getsockopt(sockets[i].fd, SOL_SOCKET, SO_ERROR, &error, &size) == 0, error == 0,
                   sockets[i].revents & Int16(POLLOUT) != 0, sockets[i].revents & Int16(POLLHUP) == 0 {
                    open.append(asked[i])
                }
                close(sockets[i].fd)
                sockets.remove(at: i)
                asked.remove(at: i)
            }
        }
        return open
    }
}
