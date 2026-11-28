package com.moispano.lite;

import androidx.exifinterface.media.ExifInterface;

import org.opencv.android.OpenCVLoader;
import org.opencv.geometry.Geometry;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.DMatch;
import org.opencv.core.KeyPoint;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.core.MatOfDMatch;
import org.opencv.core.MatOfKeyPoint;
import org.opencv.core.MatOfPoint;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.Rect;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.features.DescriptorMatcher;
import org.opencv.features.ORB;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Lightweight ORB + homography panorama compositor using modules present in the official AAR. */
final class OpenCvPanorama {
    private static final int MAX_IMAGE_WIDTH = 1280;
    private static final int MAX_CANVAS_WIDTH = 7000;
    private static final int MAX_CANVAS_HEIGHT = 4096;
    private static final int MIN_GOOD_MATCHES = 12;

    /**
     * Output tiers for the pose-based stitcher.  The old code hard-coded 2048x1024, which is
     * exactly what a 1080p capture can resolve anyway; the higher tiers exist for the 4K
     * capture path and for users who would rather wait than lose detail.  {@code decodeWidth}
     * caps the source frame before reprojection - reprojecting 1920px frames into a 2048px
     * canvas was resampling down twice and cost sharpness for nothing.
     */
    enum Quality {
        STANDARD("标准", 2048, 1024, 1280, 1.0),
        HIGH("高清", 4096, 2048, 1920, 1.0),
        ULTRA("超清", 6144, 3072, 2560, 1.0);

        final String label;
        final int width;
        final int height;
        final int decodeWidth;
        final double sampleScale;

        Quality(String label, int width, int height, int decodeWidth, double sampleScale) {
            this.label = label;
            this.width = width;
            this.height = height;
            this.decodeWidth = decodeWidth;
            this.sampleScale = sampleScale;
        }

        String describe() {
            return label + " " + width + "×" + height;
        }
    }

    /** Standard tier: what every caller got before quality tiers existed. */
    static final Quality DEFAULT_QUALITY = Quality.STANDARD;

    private OpenCvPanorama() {
    }

    private static final class PoseFrame {
        Mat image;
        double theta;
    }

    private static final class Frame {
        Mat image;
        Mat gray;
        MatOfKeyPoint keyPoints;
        Mat descriptors;
        Mat transform;
        Point[] corners;
    }

    static void stitch(List<byte[]> jpegFrames, List<Double> yawFrames,
                       double horizontalFovDegrees, File output) throws IOException {
        stitch(jpegFrames, yawFrames, horizontalFovDegrees, output, DEFAULT_QUALITY);
    }

    static void stitch(List<byte[]> jpegFrames, List<Double> yawFrames,
                       double horizontalFovDegrees, File output, Quality quality)
            throws IOException {
        if (!OpenCVLoader.initDebug()) {
            throw new IOException("OpenCV 原生库加载失败");
        }
        if (canUsePose(yawFrames, horizontalFovDegrees)) {
            stitchEquirectSharp(jpegFrames, yawFrames, horizontalFovDegrees, output, quality);
        } else {
            // Feature-matched fallback has no pose to reproject with, so it cannot honour a
            // canvas tier; it also caps its own canvas.  Standard tier it is.
            stitch(jpegFrames, output);
        }
    }

    private static boolean canUsePose(List<Double> yawFrames, double horizontalFovDegrees) {
        if (yawFrames == null || yawFrames.size() < 4
                || horizontalFovDegrees < 10.0 || horizontalFovDegrees > 150.0) {
            return false;
        }
        double first = yawFrames.get(0);
        double minimum = Double.MAX_VALUE;
        double maximum = -Double.MAX_VALUE;
        for (double yaw : yawFrames) {
            if (!Double.isFinite(yaw)) {
                return false;
            }
            double angle = first - yaw;
            minimum = Math.min(minimum, angle);
            maximum = Math.max(maximum, angle);
        }
        double span = maximum - minimum;
        return span >= 5.2 && span <= Math.PI * 2.0 * 1.25;
    }

    private static void stitchEquirectSharp(List<byte[]> jpegFrames, List<Double> yawFrames,
                                            double horizontalFovDegrees, File output,
                                            Quality quality) throws IOException {
        if (jpegFrames.size() < 2 || jpegFrames.size() != yawFrames.size()) {
            throw new IOException("姿态拼接需要完整的帧和姿态列表");
        }
        List<PoseFrame> frames = new ArrayList<>();
        try {
            double firstYaw = yawFrames.get(0);
            double tLast = firstYaw - yawFrames.get(yawFrames.size() - 1);
            double direction = tLast >= 0 ? 1.0 : -1.0;
            double minimum = Double.MAX_VALUE;
            double maximum = -Double.MAX_VALUE;
            for (int i = 0; i < jpegFrames.size(); i++) {
                double angle = direction * (firstYaw - yawFrames.get(i));
                minimum = Math.min(minimum, angle);
                maximum = Math.max(maximum, angle);
                PoseFrame poseFrame = decodeForPose(jpegFrames.get(i), quality.decodeWidth);
                poseFrame.theta = angle;
                frames.add(poseFrame);
            }
            double fullTurn = Math.PI * 2.0;
            for (PoseFrame frame : frames) {
                frame.theta -= minimum;
                if (frame.theta >= fullTurn - 0.001) {
                    frame.theta = 0.0;
                }
            }
            frames.sort((a, b) -> Double.compare(a.theta, b.theta));
            DebugLog.append("CV", String.format(java.util.Locale.US,
                    "sharp pose stitch frames=%d span=%.4f rad quality=%s",
                    frames.size(), maximum - minimum, quality));

            int width = quality.width;
            int height = quality.height;

            // Common vertical window: all frames fade at the same latitude, so the top and
            // bottom of the content band become smooth instead of a scalloped union of frames.
            float[] verticalFade = new float[height];
            if (!frames.isEmpty() && frames.get(0).image != null) {
                double imageWidth = frames.get(0).image.cols();
                double imageHeight = frames.get(0).image.rows();
                double focal = imageWidth / (2.0 * Math.tan(Math.toRadians(horizontalFovDegrees) / 2.0));
                double verticalFov = 2.0 * Math.atan((imageHeight / 2.0) / focal);
                double limit = Math.min(Math.PI / 2.0, verticalFov / 2.0 - Math.toRadians(0.6));
                double feather = Math.toRadians(1.2);
                for (int y = 0; y < height; y++) {
                    double latitude = Math.PI / 2.0 - Math.PI * y / height;
                    double distance = Math.abs(latitude);
                    if (distance >= limit) {
                        verticalFade[y] = 0.0f;
                    } else {
                        double t = Math.min(1.0, (limit - distance) / feather);
                        verticalFade[y] = (float) (t * t * (3.0 - 2.0 * t));
                    }
                }
            } else {
                java.util.Arrays.fill(verticalFade, 1.0f);
            }

            // For every longitude, only the two nearest frame centres can contribute.  The
            // blend zone is 2 degrees wide; away from it a pixel is taken from one frame only.
            int[] candidateA = new int[width];
            int[] candidateB = new int[width];
            float[] mixA = new float[width];
            double blend = Math.toRadians(2.0);
            for (int x = 0; x < width; x++) {
                double longitude = Math.PI * 2.0 * (x + 0.5) / width;
                double best = Double.MAX_VALUE;
                double second = Double.MAX_VALUE;
                int bestIndex = 0;
                int secondIndex = 0;
                for (int i = 0; i < frames.size(); i++) {
                    double difference = Math.abs(wrapAngle(longitude - frames.get(i).theta));
                    if (difference < best) {
                        second = best;
                        secondIndex = bestIndex;
                        best = difference;
                        bestIndex = i;
                    } else if (difference < second) {
                        second = difference;
                        secondIndex = i;
                    }
                }
                candidateA[x] = bestIndex;
                candidateB[x] = secondIndex;
                if (frames.size() < 2 || second - best >= blend) {
                    mixA[x] = 1.0f;
                } else {
                    double t = (second - best) / blend;
                    mixA[x] = (float) (0.5 + 0.5 * t);
                }
            }

            // Everything above is width- or height-sized: cheap at any tier.  Everything below
            // is canvas-sized, so it runs one horizontal band at a time.  A 6144x3072 canvas
            // needs 226 MB as CV_32FC3 plus 75 MB of weights; the per-frame direction and
            // sample-map buffers used to be three more full-canvas float arrays (another
            // ~680 MB at that tier), which is what made the old single-shot allocation OOM.
            // Keeping only one band resident caps the transient allocation regardless of tier.
            int bandRows = Math.max(64, Math.min(height, 2_000_000 / Math.max(1, width)));

            Mat canvas = Mat.zeros(height, width, CvType.CV_32FC3);
            Mat weights = Mat.zeros(height, width, CvType.CV_32FC1);
            try {
                for (int bandStart = 0; bandStart < height; bandStart += bandRows) {
                    int bandHeight = Math.min(bandRows, height - bandStart);
                    int count = width * bandHeight;
                    float[] dx = new float[count];
                    float[] dy = new float[count];
                    float[] dz = new float[count];
                    int offset = 0;
                    for (int row = 0; row < bandHeight; row++) {
                        int y = bandStart + row;
                        double latitude = Math.PI / 2.0 - Math.PI * y / height;
                        double cosLatitude = Math.cos(latitude);
                        double sinLatitude = Math.sin(latitude);
                        for (int x = 0; x < width; x++) {
                            double longitude = Math.PI * 2.0 * (x + 0.5) / width;
                            dx[offset] = (float) (Math.sin(longitude) * cosLatitude);
                            dy[offset] = (float) sinLatitude;
                            dz[offset] = (float) (Math.cos(longitude) * cosLatitude);
                            offset++;
                        }
                    }

                    Mat canvasBand = canvas.submat(bandStart, bandStart + bandHeight, 0, width);
                    Mat weightsBand = weights.submat(bandStart, bandStart + bandHeight, 0, width);
                    try {
                        for (int index = 0; index < frames.size(); index++) {
                            PoseFrame frame = frames.get(index);
                            Mat image = frame.image;
                            int imageWidth = image.cols();
                            int imageHeight = image.rows();
                            double focal = imageWidth
                                    / (2.0 * Math.tan(Math.toRadians(horizontalFovDegrees) / 2.0));
                            double centerX = imageWidth / 2.0;
                            double centerY = imageHeight / 2.0;
                            double sinTheta = Math.sin(frame.theta);
                            double cosTheta = Math.cos(frame.theta);
                            double forwardX = sinTheta;
                            double forwardZ = cosTheta;
                            double rightX = cosTheta;
                            double rightZ = -sinTheta;
                            double edgeLimit = 0.04 * Math.min(imageWidth, imageHeight);

                            float[] mapX = new float[count];
                            float[] mapY = new float[count];
                            float[] weight = new float[count];
                            offset = 0;
                            for (int row = 0; row < bandHeight; row++) {
                                float vf = verticalFade[bandStart + row];
                                for (int x = 0; x < width; x++) {
                                    float mix;
                                    if (candidateA[x] == index) {
                                        mix = mixA[x];
                                    } else if (candidateB[x] == index) {
                                        mix = 1.0f - mixA[x];
                                    } else {
                                        mix = 0.0f;
                                    }
                                    if (mix <= 0.0f || vf <= 0.0f) {
                                        offset++;
                                        continue;
                                    }
                                    float wx = dx[offset];
                                    float wy = dy[offset];
                                    float wz = dz[offset];
                                    double dot = wx * forwardX + wz * forwardZ;
                                    if (dot <= 0.05) {
                                        offset++;
                                        continue;
                                    }
                                    double cameraX = wx * rightX + wz * rightZ;
                                    double cameraY = wy;
                                    double u = focal * cameraX / dot + centerX;
                                    double v = centerY - focal * cameraY / dot;
                                    if (u < 0 || u >= imageWidth - 1 || v < 0 || v >= imageHeight - 1) {
                                        offset++;
                                        continue;
                                    }
                                    double edge = Math.min(Math.min(u, imageWidth - 1 - u),
                                            Math.min(v, imageHeight - 1 - v));
                                    double fade = Math.min(1.0, edge / edgeLimit);
                                    double value = mix * fade * vf;
                                    if (value <= 0.0) {
                                        offset++;
                                        continue;
                                    }
                                    mapX[offset] = (float) u;
                                    mapY[offset] = (float) v;
                                    weight[offset] = (float) value;
                                    offset++;
                                }
                            }

                            Mat mapXMat = new Mat(bandHeight, width, CvType.CV_32FC1);
                            Mat mapYMat = new Mat(bandHeight, width, CvType.CV_32FC1);
                            Mat weightMat = new Mat(bandHeight, width, CvType.CV_32FC1);
                            mapXMat.put(0, 0, mapX);
                            mapYMat.put(0, 0, mapY);
                            weightMat.put(0, 0, weight);
                            Mat warped = new Mat();
                            Imgproc.remap(image, warped, mapXMat, mapYMat, Imgproc.INTER_LINEAR,
                                    Core.BORDER_CONSTANT, new Scalar(0, 0, 0));
                            Mat warpedFloat = new Mat();
                            warped.convertTo(warpedFloat, CvType.CV_32FC3);
                            Mat weightColor = new Mat();
                            Imgproc.cvtColor(weightMat, weightColor, Imgproc.COLOR_GRAY2BGR);
                            Mat weighted = new Mat();
                            Core.multiply(warpedFloat, weightColor, weighted);
                            Core.add(canvasBand, weighted, canvasBand);
                            Core.add(weightsBand, weightMat, weightsBand);
                            warped.release();
                            warpedFloat.release();
                            weightColor.release();
                            weighted.release();
                            mapXMat.release();
                            mapYMat.release();
                            weightMat.release();
                        }
                    } finally {
                        canvasBand.release();
                        weightsBand.release();
                    }
                    DebugLog.append("CV", "sharp band " + bandStart + ".."
                            + (bandStart + bandHeight) + " of " + height);
                }
            } catch (OutOfMemoryError error) {
                canvas.release();
                weights.release();
                throw error;
            }

            Mat result = new Mat();
            try {
                // Normalise band by band as well: a full-canvas inverse plus a full-canvas
                // CV_32FC3 product is another ~300 MB at the top tier.
                for (int bandStart = 0; bandStart < height; bandStart += bandRows) {
                    int bandHeight = Math.min(bandRows, height - bandStart);
                    Mat canvasBand = canvas.submat(bandStart, bandStart + bandHeight, 0, width);
                    Mat weightsBand = weights.submat(bandStart, bandStart + bandHeight, 0, width);
                    Mat safeWeights = new Mat();
                    Mat inverse = new Mat();
                    Mat inverseColor = new Mat();
                    Mat resultFloat = new Mat();
                    Mat resultBand = new Mat();
                    Core.max(weightsBand, new Scalar(0.000001), safeWeights);
                    Core.divide(1.0, safeWeights, inverse);
                    Imgproc.cvtColor(inverse, inverseColor, Imgproc.COLOR_GRAY2BGR);
                    Core.multiply(canvasBand, inverseColor, resultFloat);
                    resultFloat.convertTo(resultBand, CvType.CV_8UC3);
                    if (result.empty()) {
                        result.create(height, width, CvType.CV_8UC3);
                    }
                    resultBand.copyTo(result.submat(bandStart, bandStart + bandHeight, 0, width));
                    canvasBand.release();
                    weightsBand.release();
                    safeWeights.release();
                    inverse.release();
                    inverseColor.release();
                    resultFloat.release();
                    resultBand.release();
                }

                // No trim. The equirectangular projection is defined as 2:1 - a full sphere of
                // latitude. Cutting the empty top and bottom bands produced a 5:1 strip, which is
                // no longer that projection: a 360 viewer has to squeeze it back onto the sphere,
                // and every viewer that identifies panoramas by aspect ratio (including this
                // app's own) stops recognising it. The empty bands are a stitching problem, not
                // something the file format should carry a workaround for.
                if (!Imgcodecs.imwrite(output.getAbsolutePath(), result)) {
                    throw new IOException("无法写入全景图");
                }
                DebugLog.append("CV", "sharp pose equirect written " + width + "x" + height
                        + " (" + quality + ")");
            } finally {
                canvas.release();
                weights.release();
                result.release();
            }
        } finally {
            for (PoseFrame frame : frames) {
                if (frame.image != null) {
                    frame.image.release();
                }
            }
        }
    }

    private static double wrapAngle(double angle) {
        while (angle > Math.PI) angle -= Math.PI * 2.0;
        while (angle < -Math.PI) angle += Math.PI * 2.0;
        return angle;
    }

    private static PoseFrame decodeForPose(byte[] jpeg, int maxWidth) throws IOException {
        MatOfByte encoded = new MatOfByte(jpeg);
        // Decode the raw sensor orientation first, then apply EXIF exactly once.  Without
        // IGNORE_ORIENTATION OpenCV already rotates the JPEG and applyExifOrientation would
        // rotate it a second time, turning a portrait frame into a landscape one.
        Mat decoded = Imgcodecs.imdecode(encoded,
                Imgcodecs.IMREAD_COLOR | Imgcodecs.IMREAD_IGNORE_ORIENTATION);
        encoded.release();
        if (decoded.empty()) {
            decoded.release();
            throw new IOException("有一张拍摄帧无法解码");
        }
        decoded = applyExifOrientation(decoded, jpeg);
        double scale = Math.min(1.0, Math.min(maxWidth / (double) decoded.cols(),
                maxWidth * 0.75 / decoded.rows()));
        if (scale < 1.0) {
            Mat resized = new Mat();
            Imgproc.resize(decoded, resized,
                    new Size(Math.round(decoded.cols() * scale), Math.round(decoded.rows() * scale)),
                    0, 0, Imgproc.INTER_AREA);
            decoded.release();
            decoded = resized;
        }
        PoseFrame frame = new PoseFrame();
        frame.image = decoded;
        return frame;
    }

    static void stitch(List<byte[]> jpegFrames, File output) throws IOException {
        if (jpegFrames.size() < 2) {
            throw new IOException("至少需要两张照片");
        }
        List<Frame> frames = new ArrayList<>();
        // Default FAST threshold 20 drops to only ~250 corners on a blank wall, which
        // breaks the 18→19 pair.  A lower threshold keeps enough features on low-texture
        // frames while RANSAC still rejects the bad ones.
        ORB orb = ORB.create(1800, 1.2f, 8, 15, 0, 2, ORB.HARRIS_SCORE, 31, 5);
        try {
            for (byte[] jpeg : jpegFrames) {
                frames.add(decodeAndDescribe(jpeg, orb));
            }
            estimateTransforms(frames);
            compose(frames, output);
        } finally {
            for (Frame frame : frames) {
                release(frame);
            }
        }
    }

    private static Frame decodeAndDescribe(byte[] jpeg, ORB orb) throws IOException {
        MatOfByte encoded = new MatOfByte(jpeg);
        Mat decoded = Imgcodecs.imdecode(encoded,
                Imgcodecs.IMREAD_COLOR | Imgcodecs.IMREAD_IGNORE_ORIENTATION);
        encoded.release();
        if (decoded.empty()) {
            decoded.release();
            throw new IOException("有一张拍摄帧无法解码");
        }
        decoded = applyExifOrientation(decoded, jpeg);
        Frame frame = new Frame();
        frame.image = decoded;
        double scale = Math.min(1.0, Math.min(MAX_IMAGE_WIDTH / (double) decoded.cols(),
                1600.0 / decoded.rows()));
        if (scale < 1.0) {
            Mat resized = new Mat();
            Imgproc.resize(decoded, resized,
                    new Size(Math.round(decoded.cols() * scale), Math.round(decoded.rows() * scale)),
                    0, 0, Imgproc.INTER_AREA);
            decoded.release();
            frame.image = resized;
        }
        frame.gray = new Mat();
        Imgproc.cvtColor(frame.image, frame.gray, Imgproc.COLOR_BGR2GRAY);
        frame.keyPoints = new MatOfKeyPoint();
        frame.descriptors = new Mat();
        orb.detectAndCompute(frame.gray, new Mat(), frame.keyPoints, frame.descriptors);
        if (frame.descriptors.empty()) {
            throw new IOException("画面缺少可用纹理，请对准有细节的场景");
        }
        frame.transform = Mat.eye(3, 3, CvType.CV_64F);
        frame.corners = new Point[]{
                new Point(0, 0), new Point(frame.image.cols(), 0),
                new Point(frame.image.cols(), frame.image.rows()), new Point(0, frame.image.rows())};
        return frame;
    }

    private static Mat applyExifOrientation(Mat image, byte[] jpeg) {
        int orientation;
        try (ByteArrayInputStream input = new ByteArrayInputStream(jpeg)) {
            ExifInterface exif = new ExifInterface(input);
            orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (Exception ignored) {
            return image;
        }
        if (orientation == ExifInterface.ORIENTATION_NORMAL || orientation == ExifInterface.ORIENTATION_UNDEFINED) {
            return image;
        }
        Mat transformed = new Mat();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                Core.flip(image, transformed, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                Core.rotate(image, transformed, Core.ROTATE_180);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                Core.flip(image, transformed, 0);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                Core.transpose(image, transformed);
                break;
            case ExifInterface.ORIENTATION_ROTATE_90:
                Core.rotate(image, transformed, Core.ROTATE_90_CLOCKWISE);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                Core.transpose(image, transformed);
                Core.flip(transformed, transformed, -1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                Core.rotate(image, transformed, Core.ROTATE_90_COUNTERCLOCKWISE);
                break;
            default:
                transformed.release();
                return image;
        }
        image.release();
        return transformed;
    }

    private static void estimateTransforms(List<Frame> frames) throws IOException {
        DescriptorMatcher matcher = DescriptorMatcher.create(DescriptorMatcher.BRUTEFORCE_HAMMING);
        for (int index = 1; index < frames.size(); index++) {
            Frame previous = frames.get(index - 1);
            Frame current = frames.get(index);
            List<MatOfDMatch> knn = new ArrayList<>();
            matcher.knnMatch(current.descriptors, previous.descriptors, knn, 2);
            KeyPoint[] currentKeyPoints = current.keyPoints.toArray();
            KeyPoint[] previousKeyPoints = previous.keyPoints.toArray();
            List<Point> currentPoints = new ArrayList<>();
            List<Point> previousPoints = new ArrayList<>();
            for (MatOfDMatch pair : knn) {
                DMatch[] matches = pair.toArray();
                pair.release();
                if (matches.length >= 2 && matches[0].distance < 0.76f * matches[1].distance) {
                    currentPoints.add(currentKeyPoints[matches[0].queryIdx].pt);
                    previousPoints.add(previousKeyPoints[matches[0].trainIdx].pt);
                }
            }
            if (currentPoints.size() < MIN_GOOD_MATCHES) {
                throw new IOException("第 " + (index + 1)
                        + " 张与前一张重叠不足（OpenCV 引擎）；360° 全景请改用 DMD 原生引擎");
            }
            MatOfPoint2f source = new MatOfPoint2f();
            MatOfPoint2f destination = new MatOfPoint2f();
            source.fromList(currentPoints);
            destination.fromList(previousPoints);
            Mat inliers = new Mat();
            Mat homography = Geometry.findHomography(source, destination, Geometry.RANSAC, 3.0, inliers);
            source.release();
            destination.release();
            if (homography.empty() || Core.countNonZero(inliers) < MIN_GOOD_MATCHES) {
                homography.release();
                inliers.release();
                throw new IOException("第 " + (index + 1)
                        + " 张匹配不稳定（OpenCV 引擎）；360° 全景请改用 DMD 原生引擎");
            }
            inliers.release();
            normalize(homography);
            Mat global = new Mat();
            Core.gemm(previous.transform, homography, 1.0, new Mat(), 0.0, global);
            homography.release();
            current.transform.release();
            current.transform = global;
        }
    }

    private static void compose(List<Frame> frames, File output) throws IOException {
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        List<Point[]> projectedCorners = new ArrayList<>();
        for (Frame frame : frames) {
            MatOfPoint2f source = new MatOfPoint2f();
            MatOfPoint2f projected = new MatOfPoint2f();
            source.fromArray(frame.corners);
            Core.perspectiveTransform(source, projected, frame.transform);
            source.release();
            Point[] points = projected.toArray();
            projected.release();
            projectedCorners.add(points);
            for (Point point : points) {
                if (!Double.isFinite(point.x) || !Double.isFinite(point.y)) {
                    throw new IOException("拼接变换无效，请减少拍摄张数并重试");
                }
                minX = Math.min(minX, point.x);
                minY = Math.min(minY, point.y);
                maxX = Math.max(maxX, point.x);
                maxY = Math.max(maxY, point.y);
            }
        }
        double width = Math.ceil(maxX - minX) + 2;
        double height = Math.ceil(maxY - minY) + 2;
        if (width < 16 || height < 16) {
            throw new IOException("拼接范围无效，请重新拍摄");
        }
        if (frames.size() >= 10 && width < height * 1.15) {
            throw new IOException(String.format(
                    "OpenCV 顺序拼接在 360° 场景累计漂移过大（画布 %.0f×%.0f），无法生成有效全景；请改用 DMD 原生引擎",
                    width, height));
        }
        double scale = Math.min(1.0, Math.min(MAX_CANVAS_WIDTH / width, MAX_CANVAS_HEIGHT / height));
        int canvasWidth = Math.max(16, (int) Math.round(width * scale));
        int canvasHeight = Math.max(16, (int) Math.round(height * scale));

        Mat canvas = Mat.zeros(canvasHeight, canvasWidth, CvType.CV_32FC3);
        Mat weights = Mat.zeros(canvasHeight, canvasWidth, CvType.CV_32FC1);
        for (Frame frame : frames) {
            Mat adjusted = new Mat();
            Core.gemm(frame.transform, Mat.eye(3, 3, CvType.CV_64F), 1.0, new Mat(), 0.0, adjusted);
            adjusted.put(0, 2, adjusted.get(0, 2)[0] - minX);
            adjusted.put(1, 2, adjusted.get(1, 2)[0] - minY);
            Mat scaledTransform = new Mat();
            Mat scaleMatrix = Mat.eye(3, 3, CvType.CV_64F);
            scaleMatrix.put(0, 0, scale);
            scaleMatrix.put(1, 1, scale);
            Core.gemm(scaleMatrix, adjusted, 1.0, new Mat(), 0.0, scaledTransform);
            adjusted.release();
            scaleMatrix.release();

            Mat warped = new Mat();
            Imgproc.warpPerspective(frame.image, warped, scaledTransform, new Size(canvasWidth, canvasHeight),
                    Imgproc.INTER_LINEAR, Core.BORDER_CONSTANT, new Scalar(0, 0, 0));
            Mat mask = featherMask(frame.image.size());
            Mat warpedMask = new Mat();
            Imgproc.warpPerspective(mask, warpedMask, scaledTransform, new Size(canvasWidth, canvasHeight));
            mask.release();
            scaledTransform.release();

            Mat warpedFloat = new Mat();
            Mat maskFloat = new Mat();
            warped.convertTo(warpedFloat, CvType.CV_32FC3);
            warpedMask.convertTo(maskFloat, CvType.CV_32FC1, 1.0 / 255.0);
            warped.release();
            warpedMask.release();
            Mat maskColor = new Mat();
            Mat weighted = new Mat();
            Imgproc.cvtColor(maskFloat, maskColor, Imgproc.COLOR_GRAY2BGR);
            Core.multiply(warpedFloat, maskColor, weighted);
            Core.add(canvas, weighted, canvas);
            Core.add(weights, maskFloat, weights);
            warpedFloat.release();
            maskFloat.release();
            maskColor.release();
            weighted.release();
        }

        Mat safeWeights = new Mat();
        Mat inverse = new Mat();
        Mat inverseColor = new Mat();
        Mat resultFloat = new Mat();
        Mat result = new Mat();
        Core.max(weights, new Scalar(0.000001), safeWeights);
        Core.divide(1.0, safeWeights, inverse);
        Imgproc.cvtColor(inverse, inverseColor, Imgproc.COLOR_GRAY2BGR);
        Core.multiply(canvas, inverseColor, resultFloat);
        resultFloat.convertTo(result, CvType.CV_8UC3);
        canvas.release();
        weights.release();
        safeWeights.release();
        inverse.release();
        inverseColor.release();
        resultFloat.release();

        // No crop here either: same reason as stitchEquirectSharp. The output keeps the 2:1
        // equirectangular shape so every viewer - including this app's own - still reads it as a
        // 360 panorama. The dead bands are the stitcher's problem, not the file's.
        if (!Imgcodecs.imwrite(output.getAbsolutePath(), result)) {
            throw new IOException("无法写入拼接结果");
        }
        result.release();
    }

    private static Mat featherMask(Size size) {
        Mat mask = Mat.zeros((int) size.height, (int) size.width, CvType.CV_8UC1);
        int inset = Math.max(4, Math.min(24, Math.min((int) size.width, (int) size.height) / 30));
        Imgproc.rectangle(mask, new Point(inset, inset), new Point(size.width - inset - 1, size.height - inset - 1),
                new Scalar(255), -1);
        Imgproc.GaussianBlur(mask, mask, new Size(31, 31), 0);
        return mask;
    }

    private static void normalize(Mat homography) {
        double value = homography.get(2, 2)[0];
        if (Math.abs(value) > 1e-12) {
            for (int row = 0; row < 3; row++) {
                for (int column = 0; column < 3; column++) {
                    homography.put(row, column, homography.get(row, column)[0] / value);
                }
            }
        }
    }

    private static void release(Frame frame) {
        if (frame.image != null) frame.image.release();
        if (frame.gray != null) frame.gray.release();
        if (frame.keyPoints != null) frame.keyPoints.release();
        if (frame.descriptors != null) frame.descriptors.release();
        if (frame.transform != null) frame.transform.release();
    }
}
