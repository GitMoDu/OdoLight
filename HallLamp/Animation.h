// Animation.h

#ifndef _ANIMATION_h
#define _ANIMATION_h

class Animation
{
	template<class PointType>
	class TemplateAnimator
	{
	public:
		uint32_t StartTimestamp = 0;
		uint32_t DurationMillis = 0;

		PointType Start{};
		PointType End{};

		bool Finished = false;

	public:
		void AnimateTo(const uint32_t animationDuration, PointType& startPoint, PointType& endPoint)
		{
			if (AnimateToPoint(startPoint, endPoint))
			{
				Finished = false;
				StartTimestamp = millis();
				DurationMillis = animationDuration;
			}
		}

		void Step(const uint32_t timestamp, PointType& animationPoint)
		{
			const uint32_t animationElapsed = timestamp - StartTimestamp;

			if (!Finished && animationElapsed >= DurationMillis)
			{
				Finished = true;
			}

			StepPoint(timestamp, animationElapsed, animationPoint);
		}

	protected:
		virtual void StepPoint(const uint32_t timestamp, const uint32_t animationElapsed, PointType& animationPoint) {}
		virtual const bool AnimateToPoint(PointType& startPoint, PointType& endPoint) { return false; }

	protected:
		const uint16_t ScaleElapsed(const uint32_t animationElapsed, const uint16_t start, const uint16_t end)
		{
			return ScaleProgress((uint16_t)(((uint64_t)animationElapsed * UINT16_MAX) / DurationMillis), start, end);
		}

		const uint16_t ScaleProgress(const uint16_t progress, const uint16_t start, const uint16_t end)
		{
			return (((uint32_t)start * (UINT16_MAX - progress)) / UINT16_MAX)
				+ (((uint32_t)end * progress) / UINT16_MAX);
		}
	};
};
#endif

