/*
    This file is part of RouteConverter.

    RouteConverter is free software; you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation; either version 2 of the License, or
    (at your option) any later version.

    RouteConverter is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with RouteConverter; if not, write to the Free Software
    Foundation, Inc., 51 Franklin St, Fifth Floor, Boston, MA  02110-1301  USA

    Copyright (C) 2007 Christian Pesch. All Rights Reserved.
*/
package slash.navigation.download.performer;

import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.io.HttpClientResponseHandler;
import slash.navigation.download.Action;
import slash.navigation.download.Checksum;
import slash.navigation.download.Download;
import slash.navigation.download.FileAndChecksum;
import slash.navigation.download.State;
import slash.navigation.download.actions.Copier;
import slash.navigation.download.actions.Extractor;
import slash.navigation.download.actions.Validator;
import slash.navigation.download.executor.DownloadExecutor;
import slash.navigation.download.executor.ModelUpdater;
import slash.navigation.rest.Get;
import slash.navigation.rest.ReadRequest;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.logging.Logger;

import static java.lang.String.format;
import static java.lang.System.currentTimeMillis;
import static java.util.logging.Level.FINE;
import static java.util.logging.Level.INFO;
import static java.util.logging.Logger.getLogger;
import static slash.common.io.Directories.ensureDirectory;
import static slash.common.io.Files.setLastModified;
import static slash.common.type.CompactCalendar.fromMillis;
import static slash.navigation.download.NewerBuildPolicy.isCompleteBuild;
import static slash.navigation.download.NewerBuildPolicy.isNewerBuild;
import static slash.navigation.download.State.*;

/**
 * What the {@link DownloadExecutor} performs for {@link Action#Copy}, {@link Action#Extract}, {@link Action#Flatten}.
 */
public class GetPerformer implements ActionPerformer {
    private static final Logger log = getLogger(GetPerformer.class.getName());

    private DownloadExecutor downloadExecutor;

    public void setDownloadExecutor(DownloadExecutor downloadExecutor) {
        this.downloadExecutor = downloadExecutor;
    }

    private Download getDownload() {
        return downloadExecutor.getDownload();
    }

    private ModelUpdater getModelUpdater() {
        return downloadExecutor.getModelUpdater();
    }

    private boolean canResume() {
        Checksum checksum = getDownload().getFile().getExpectedChecksum();
        return getDownload().getTempFile().exists() && getDownload().getTempFile().length() > 0 &&
                checksum != null && checksum.getContentLength() != null &&
                checksum.getContentLength() > getDownload().getTempFile().length();
    }

    private Result resume() throws IOException {
        downloadExecutor.updateState(Resuming);

        long fileSize = getDownload().getTempFile().length();
        Long contentLength = getDownload().getFile().getExpectedChecksum() != null ? getDownload().getFile().getExpectedChecksum().getContentLength() : null;
        Long rangeEnd = TransferCompleteness.resumeRangeEnd(contentLength);
        log.info(format("Resuming bytes %d-%s from %s", fileSize, rangeEnd != null ? rangeEnd.toString() : "?", getDownload().getUrl()));

        Get request = new Get(getDownload().getUrl());
        request.setCacheControlNoCache();
        request.setRange(fileSize, rangeEnd);

        return request.execute(new HttpClientResponseHandler<Result>() {
            public Result handleResponse(ClassicHttpResponse response) throws IOException {
                log.info(format("Resume from %s returned with status code %s", getDownload().getUrl(), request.getStatusCode()));
                if (request.isPartialContent()) {
                    getModelUpdater().expectingBytes(contentLength != null ? contentLength : request.getContentLength() != null ? request.getContentLength() : 0);
                    InputStream inputStream = response.getEntity().getContent();
                    new Copier(getModelUpdater()).copyAndClose(inputStream, new FileOutputStream(getDownload().getTempFile(), true), fileSize, contentLength);

                    Long expectedBytesOnDisk = TransferCompleteness.expectedBytesOnDisk(fileSize, request.getContentLength());
                    long bytesOnDisk = getDownload().getTempFile().length();
                    if (!TransferCompleteness.isComplete(bytesOnDisk, expectedBytesOnDisk)) {
                        log.warning(format("Resume from %s delivered %d bytes, expected %d", getDownload().getUrl(), bytesOnDisk, expectedBytesOnDisk));
                        return Result.incomplete(request, TransferCompleteness.keepForResume(bytesOnDisk, expectedBytesOnDisk));
                    }
                    return new Result(request, true);
                }
                return new Result(request, false);
            }
        });
    }

    private Result download() throws IOException {
        downloadExecutor.updateState(Downloading);

        Long contentLength = getDownload().getFile().getExpectedChecksum() != null ? getDownload().getFile().getExpectedChecksum().getContentLength() : null;
        // announce catalog files, which may be large; for all others the line at the end is enough
        log.log(contentLength != null ? INFO : FINE, format("Downloading %s from %s with ETag %s", contentLength != null ? contentLength + " bytes" : "an unknown number of bytes", getDownload().getUrl(), getDownload().getETag()));

        Get request = new Get(getDownload().getUrl());
        request.setCacheControlNoCache();
        // avoid GZIP'ed transfers: the completeness check below compares bytes on disk against the
        // announced Content-Length, which would be the compressed size if the entity got re-inflated
        request.disableContentCompression();
        if (new Validator(getDownload()).isExistsTargets() && getDownload().getETag() != null)
            request.setIfNoneMatch(getDownload().getETag());

        long start = currentTimeMillis();
        Result result = request.execute(response -> {
            HttpEntity entity = response.getEntity();
            // 304 results don't have a body
            if (request.isSuccessful() && entity != null) {
                InputStream inputStream = entity.getContent();
                Long length = contentLength;
                if (length == null)
                    length = request.getContentLength();
                if (length != null)
                    getModelUpdater().expectingBytes(length);
                new Copier(getModelUpdater()).copyAndClose(inputStream, new FileOutputStream(getDownload().getTempFile()), 0, length);

                Long expectedBytesOnDisk = request.getContentLength();
                long bytesOnDisk = getDownload().getTempFile().length();
                if (!TransferCompleteness.isComplete(bytesOnDisk, expectedBytesOnDisk)) {
                    log.warning(format("Download from %s delivered %d bytes, expected %d", getDownload().getUrl(), bytesOnDisk, expectedBytesOnDisk));
                    return Result.incomplete(request, TransferCompleteness.keepForResume(bytesOnDisk, expectedBytesOnDisk));
                }
                return new Result(request, true, request.getLastModified(), request.getContentLength());
            }
            return new Result(request, request.isSuccessful(), request.isNotModified());
        });
        log.info(format("%d %s%s, %d ms", request.getStatusCode(), getDownload().getUrl(),
                request.getContentLength() != null ? ", " + request.getContentLength() + " bytes" : "",
                currentTimeMillis() - start));
        return result;
    }

    public void run() throws IOException {
        // only the values announced by the response of this attempt may vouch for the
        // transferred file; a leftover from a previous attempt must not
        getDownload().setAnnouncedContentLength(null);
        getDownload().setAnnouncedLastModified(null);

        Result result = new Result(null, false);
        if (canResume())
            result = resume();
        if (!result.success)
            result = download();

        if (result.notModified) {
            updateDownload(getDownload(), result.request, false);
            downloadExecutor.notModified();

        } else if (result.success) {
            getDownload().setAnnouncedContentLength(result.contentLength());
            getDownload().setAnnouncedLastModified(result.lastModified);

            updateDownload(getDownload(), result.request, false);

            if(!getDownload().getTempFile().exists())
                downloadExecutor.downloadFailed();

            if (postProcess(result.lastModified)) {
                downloadExecutor.succeeded();
            } else
                downloadExecutor.postProcessFailed();

        } else {
            downloadExecutor.downloadFailed();
            if (!result.keepTempFile)
                deleteTempFileQuietly();
        }
    }

    private boolean postProcess(Long lastModified) throws IOException {
        downloadExecutor.updateState(Processing);

        bringToTarget(lastModified);

        State validationFailure = validate();
        if (validationFailure != null) {
            // delete before publishing the terminal state: downloadExecutor.updateState() wakes
            // waitForCompletion() callers immediately, who must not observe the temp file still present
            deleteTempFileQuietly();
            downloadExecutor.updateState(validationFailure);
            return false;
        }

        if (getDownload().getTempFile().exists())
            if (!getDownload().getTempFile().delete())
                throw new IOException(format("Cannot delete temp file %s", getDownload().getTempFile()));

        log.fine(format("Postprocess from %s successful", getDownload().getUrl()));
        return true;
    }

    private void deleteTempFileQuietly() {
        File tempFile = getDownload().getTempFile();
        if (tempFile.exists() && !tempFile.delete())
            log.warning(format("Cannot delete temp file %s", tempFile));
    }

    private void bringToTarget(Long lastModified) throws IOException {
        Action action = getDownload().getAction();
        switch (action) {
            case Copy -> copy(lastModified);
            case Flatten -> flatten(lastModified);
            case Extract -> extract(lastModified);
            default -> {
                // Head only checks for updates and has no target to bring the download to
            }
        }
    }

    private void copy(Long lastModified) throws IOException {
        File target = getDownload().getFile().getFile(); // a directory
        ensureDirectory(target.getParent());
        new Copier(getModelUpdater()).copyAndClose(getDownload().getTempFile(), target);
        setLastModified(target, lastModified);
        setLastModified(target, lastModified);
    }

    private void flatten(Long lastModified) throws IOException {
        File target = getDownload().getFile().getFile();
        new Extractor(getModelUpdater()).flatten(getDownload().getTempFile(), target);
        setLastModified(getDownload().getTempFile(), lastModified);
    }

    private void extract(Long lastModified) throws IOException {
        File target = getDownload().getFile().getFile(); // a directory
        new Extractor(getModelUpdater()).extract(getDownload().getTempFile(), target);
        setLastModified(target, lastModified);
        setLastModified(getDownload().getTempFile(), lastModified);
    }

    // returns the terminal State to publish on failure, or null on success
    private State validate() throws IOException {
        downloadExecutor.updateState(Validating);

        Validator validator = new Validator(getDownload());
        if (!validator.isExistsTargets()) {
            return NoFileError;
        } else if (!validator.isChecksumsValid()) {
            if (!isNewerThanCatalog(validator))
                return ChecksumError;

            log.info(format("Accepting %s: it is complete and the catalog does not know this build yet", getDownload().getUrl()));
            validator.expectedFragmentChecksumsAreCurrentChecksums();
        }

        // set expected to actual checksum for sending the expected checksum to the server later
        validator.expectedChecksumIsCurrentChecksum();
        return null;
    }

    // the upstream rebuilt the file and the catalog has not learned about it, or only about the archive
    private boolean isNewerThanCatalog(Validator validator) throws IOException {
        FileAndChecksum file = getDownload().getFile();
        return isCompleteBuild(getDownload()) &&
                (isNewerBuild(file.getActualChecksum(), file.getExpectedChecksum()) || validator.isArchiveValid());
    }

    private static Checksum extractChecksum(ReadRequest request) throws IOException {
        return new Checksum(request.getLastModified() != null ? fromMillis(request.getLastModified()) : null, request.getContentLength(), null);
    }

    static void updateDownload(Download download, ReadRequest request, boolean updateActualChecksum) throws IOException {
        download.setETag(request.getETag());
        if (updateActualChecksum || !download.getFile().getFile().exists()) {
            download.getFile().setActualChecksum(extractChecksum(request));
        } else {
            Validator validator = new Validator(download);
            validator.calculateChecksums();
        }
    }

    private record Result(Get request, boolean success, boolean notModified, Long lastModified, Long contentLength, boolean keepTempFile) {
            public Result(Get request, boolean success) {
                this(request, success, false, null, null, false);
            }

            private Result(Get request, boolean success, boolean notModified) {
                this(request, success, notModified, null, null, false);
            }

            // a full-body transfer: the response vouches for both the build and its length
            public Result(Get request, boolean success, Long lastModified, Long contentLength) {
                this(request, success, false, lastModified, contentLength, false);
            }

            // an incomplete transfer: keepTempFile tells run() whether the bytes on disk are a valid
            // prefix a later resume() can continue, or corrupt overshoot that must be deleted
            public static Result incomplete(Get request, boolean keepTempFile) {
                return new Result(request, false, false, null, null, keepTempFile);
            }
    }
}
